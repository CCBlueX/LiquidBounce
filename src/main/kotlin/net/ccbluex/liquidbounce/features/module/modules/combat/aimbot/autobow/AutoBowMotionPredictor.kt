/*
 * This file is part of LiquidBounce (https://github.com/CCBlueX/LiquidBounce)
 *
 * Copyright (c) 2015 - 2026 CCBlueX
 *
 * LiquidBounce is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * LiquidBounce is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with LiquidBounce. If not, see <https://www.gnu.org/licenses/>.
 */

package net.ccbluex.liquidbounce.features.module.modules.combat.aimbot.autobow

import net.minecraft.world.entity.Entity
import net.minecraft.world.level.CollisionGetter
import net.minecraft.world.phys.Vec3
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

internal class AutoBowSceneContext(
    val vx0: Double,
    val vz0: Double,
    val spd0: Double,
    val align: Double,
    val isBridge: Boolean,
    val isIsland: Boolean,
    val isConfined: Boolean,
    val inMelee: Boolean,
    val bridgingMode: Boolean,
    val isAdad: Boolean,
    val steadyRunner: Boolean,
    val chaseActive: Boolean,
    val sprintJumpBurst: Boolean,
    val deepFalling: Boolean,
    val accelTarget: Double,
    val climbRate: Double,
    val hopWeight: Double,
    val decay: AutoBowDecayModel,
)

internal class AutoBowModeSpec(
    val steerScale: Double,
    val decayMult: Double,
    val lateCap: Double,
    val hopDelay: Int,
    val wsScale: Double = 1.0,
    val rsCap: Double = 0.998,
)

internal object AutoBowMotionPredictor {

    fun predict(
        level: CollisionGetter,
        entity: Entity?,
        kinematics: AutoBowMotionKinematics,
        shooterEye: Vec3,
        immPosterior: DoubleArray? = null,
    ): AutoBowPredictedPath {
        val spdRaw = hypot(kinematics.vx, kinematics.vz)
        val staticThresh = if (kinematics.stats.stale == 2) 0.015 else 0.028
        val stableStanding = kinematics.onGround ||
            (kinematics.stats.recentYDisp4 < 0.12 && kinematics.context.historyLength >= 6)
        val isStaticTarget = spdRaw < staticThresh &&
            stableStanding &&
            abs(kinematics.vy) < 0.04 &&
            kinematics.context.nearestOtherDist >= 4.5
        if (isStaticTarget) {
            return staticPath(
                pos = kinematics.pos,
                applyStaticLift = !kinematics.isSneaking && !kinematics.isUsingItem,
                isSneaking = kinematics.isSneaking,
                stillTicks = kinematics.stats.stillTicks,
            )
        }

        val terrain = AutoBowTerrainQuery(level, entity)
        val scene = buildSceneContext(terrain, kinematics, shooterEye)
        val specs = buildModeSpecs(scene)
        val weights = buildModeWeights(scene, specs.size, immPosterior)
        val modeXs = Array(specs.size) { DoubleArray(HORIZON_TICKS + 1) }
        val modeYs = Array(specs.size) { DoubleArray(HORIZON_TICKS + 1) }
        val modeZs = Array(specs.size) { DoubleArray(HORIZON_TICKS + 1) }
        for (i in specs.indices) {
            val modePath = AutoBowMotionSteering.rollout(terrain, kinematics, scene, specs[i])
            modeXs[i] = modePath.xs
            modeYs[i] = modePath.ys
            modeZs[i] = modePath.zs
        }
        val basis = AutoBowMotionBayes.buildImpactRayBasis(
            shooterEye = shooterEye,
            targetPos = kinematics.pos,
            vx0 = scene.vx0,
            vz0 = scene.vz0,
            spd0 = scene.spd0,
        )
        val hitConfig = AutoBowMotionBayes.buildHitProbConfig(kinematics, scene)
        val ensemble = AutoBowModeEnsemble(
            xs = modeXs,
            ys = modeYs,
            zs = modeZs,
            weights = weights,
            basis = basis,
            hitConfig = hitConfig,
        )
        return AutoBowMotionBayes.bayesOptimalPath(kinematics, scene, ensemble)
    }

    fun leadTicks(kinematics: AutoBowMotionKinematics, delay: Int, pingTicks: Double): Double =
        kinematics.stats.effectiveAge + delay + pingTicks

    private fun staticPath(
        pos: Vec3,
        applyStaticLift: Boolean = false,
        isSneaking: Boolean = false,
        stillTicks: Int = 0,
    ): AutoBowPredictedPath {
        val size = HORIZON_TICKS + 1
        return AutoBowPredictedPath(
            xs = DoubleArray(size) { pos.x },
            ys = DoubleArray(size) { pos.y },
            zs = DoubleArray(size) { pos.z },
            hitProbs = DoubleArray(size) { 0.92 },
            applyStaticLift = applyStaticLift,
            isSneaking = isSneaking,
            stillTicks = stillTicks,
        )
    }

    private fun buildSceneContext(
        terrain: AutoBowTerrainQuery,
        k: AutoBowMotionKinematics,
        shooterEye: Vec3,
    ): AutoBowSceneContext {
        val yawRad = Math.toRadians(k.yRot)
        val lookX = -sin(yawRad)
        val lookZ = cos(yawRad)
        val rawSpd = hypot(k.vx, k.vz)
        val align = if (rawSpd > 0.02) (k.vx * lookX + k.vz * lookZ) / rawSpd else 1.0
        val speedBridge = k.xRot > 48.0 && align < -0.35 && rawSpd > 0.03
        val vel0 = effectiveVelocity(k, speedBridge)
        val spd0 = hypot(vel0.x, vel0.z)

        val openness = terrain.openness5x5(k.pos.x, k.pos.y, k.pos.z)
        val isBridge = openness <= 9
        val isIsland = openness >= 18
        val isConfined = k.context.confRadius40 < 2.8 && !speedBridge
        val inMelee = k.context.nearestOtherDist < 6.0
        val bridgingMode = (k.isSneaking || k.context.isBridging || speedBridge) && align < -0.25
        val bowDuelStrafe = isBowDuelStrafe(k = k, shooterEye = shooterEye, lookX = lookX, lookZ = lookZ, spd0 = spd0)
        val decay = AutoBowMotionDecay.buildDecayModel(
            AutoBowDecayInput(
                k = k, vel0 = vel0, align = align, speedBridge = speedBridge,
                bridgingMode = bridgingMode, inMelee = inMelee, bowDuelStrafe = bowDuelStrafe,
            )
        )
        val hopWeight = AutoBowMotionDecay.computeHopWeight(
            k = k, spd0 = spd0, align = align, bridgingMode = bridgingMode, inMelee = inMelee,
        )
        val steadyRunner = k.stats.straightness > 0.96 && k.stats.reversalCount == 0 &&
            k.dyaw4Abs < 10.0 && !isConfined && !isIsland
        val sprintJumpBurst = k.isSprinting && align > 0.72 && k.stats.straightness > 0.85 &&
            !inMelee && (k.stats.jumpCount >= 1 || !k.onGround)
        val deepFalling = !k.onGround && k.vy < -0.32 &&
            terrain.floorBelow(x = k.pos.x, y = k.pos.y, z = k.pos.z, maxDrop = 3.5, maxRise = 0.2) == null

        return AutoBowSceneContext(
            vx0 = vel0.x, vz0 = vel0.z, spd0 = spd0, align = align,
            isBridge = isBridge, isIsland = isIsland, isConfined = isConfined, inMelee = inMelee,
            bridgingMode = bridgingMode,
            isAdad = k.stats.reversalCount >= 2 && k.stats.straightness < 0.58 && !speedBridge,
            steadyRunner = steadyRunner,
            chaseActive = isChaseActive(k, lookX, lookZ, spd0),
            sprintJumpBurst = sprintJumpBurst, deepFalling = deepFalling,
            accelTarget = AutoBowMotionDecay.computeAccelTarget(k, align, spd0),
            climbRate = if (k.context.climbRate > 0.045) minOf(0.18, k.context.climbRate) else 0.0,
            hopWeight = hopWeight, decay = decay,
        )
    }

    private fun effectiveVelocity(k: AutoBowMotionKinematics, speedBridge: Boolean): Vec3 {
        val useAvg = speedBridge && hypot(k.context.avg10Vx, k.context.avg10Vz) > 0.04
        val vx0 = if (useAvg) 0.45 * k.vx + 0.55 * k.context.avg10Vx else k.vx
        val vz0 = if (useAvg) 0.45 * k.vz + 0.55 * k.context.avg10Vz else k.vz
        return Vec3(vx0, 0.0, vz0)
    }

    private fun isBowDuelStrafe(
        k: AutoBowMotionKinematics,
        shooterEye: Vec3,
        lookX: Double,
        lookZ: Double,
        spd0: Double,
    ): Boolean {
        if (!k.onGround || k.context.isHurt || k.context.nearestOtherDist < 6.0 ||
            spd0 > 0.22 || k.stats.reversalCount > 0
        ) {
            return false
        }
        val dx = shooterEye.x - k.pos.x
        val dz = shooterEye.z - k.pos.z
        val dist = hypot(dx, dz)
        return dist >= 18.0 && (dx * lookX + dz * lookZ) / dist > 0.70
    }

    private fun isChaseActive(k: AutoBowMotionKinematics, lookX: Double, lookZ: Double, spd0: Double): Boolean {
        val other = k.context.nearestOther ?: return false
        if (other.dist !in 1.2..5.5 || spd0 < 0.06) {
            return false
        }
        val odx = other.pos.x - k.pos.x
        val odz = other.pos.z - k.pos.z
        val horiz = hypot(odx, odz)
        return horiz > 1.0 && (odx * lookX + odz * lookZ) / horiz > 0.38
    }

    private fun buildModeSpecs(scene: AutoBowSceneContext): List<AutoBowModeSpec> {
        val specs = ArrayList<AutoBowModeSpec>(5)
        specs.add(AutoBowModeSpec(steerScale = 1.0, decayMult = 1.0, lateCap = 1.0, hopDelay = -1))
        specs.add(
            AutoBowModeSpec(
                steerScale = 0.35,
                decayMult = if (scene.steadyRunner) 1.45 else 1.60,
                lateCap = if (scene.steadyRunner) 1.0 else 0.88,
                hopDelay = -1,
            )
        )
        specs.add(AutoBowModeSpec(steerScale = 1.50, decayMult = 0.65, lateCap = 1.0, hopDelay = -1))
        if (scene.hopWeight > 0.05) {
            specs.add(
                AutoBowModeSpec(
                    steerScale = 1.0,
                    decayMult = if (scene.inMelee) 0.95 else 0.90,
                    lateCap = 1.0,
                    hopDelay = 0,
                )
            )
            if (scene.inMelee) {
                specs.add(AutoBowModeSpec(steerScale = 1.0, decayMult = 0.98, lateCap = 1.0, hopDelay = 4))
            }
        }
        return specs
    }

    private fun buildModeWeights(
        scene: AutoBowSceneContext,
        modeCount: Int,
        immPosterior: DoubleArray?,
    ): DoubleArray {
        var wStop = when {
            scene.isConfined -> 0.30
            scene.isIsland -> 0.26
            scene.isBridge -> 0.16
            scene.steadyRunner -> 0.14
            else -> 0.22
        }
        var wFast = when {
            scene.isConfined -> 0.22
            scene.isIsland -> 0.24
            scene.isBridge -> 0.36
            scene.steadyRunner -> 0.34
            else -> 0.28
        }
        var wNom = 1.0 - wStop - wFast
        if (immPosterior != null && immPosterior.size == 3) {
            val cNom = sqrt(wNom * maxOf(immPosterior[0], 0.05))
            val cStop = sqrt(wStop * maxOf(immPosterior[1], 0.05))
            val cFast = sqrt(wFast * maxOf(immPosterior[2], 0.05))
            val sum = cNom + cStop + cFast
            if (sum > 1.0E-9) {
                wNom = cNom / sum
                wStop = cStop / sum
                wFast = cFast / sum
            }
        }
        if (modeCount <= 3) {
            return doubleArrayOf(wNom, wStop, wFast)
        }
        val hTot = scene.hopWeight * 0.60
        val flat = 1.0 - hTot
        return if (modeCount == 5) {
            doubleArrayOf(wNom * flat, wStop * flat, wFast * flat, hTot * 0.55, hTot * 0.45)
        } else {
            doubleArrayOf(wNom * flat, wStop * flat, wFast * flat, hTot)
        }
    }
}
