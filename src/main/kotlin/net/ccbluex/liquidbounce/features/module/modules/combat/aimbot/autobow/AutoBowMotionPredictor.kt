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

import net.ccbluex.agent.simulation.PositionExtrapolation
import net.ccbluex.liquidbounce.utils.math.boxGaussianProb
import net.ccbluex.liquidbounce.utils.render.trajectory.TrajectoryInfo
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.util.Mth
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.level.CollisionGetter
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

private const val HORIZON_TICKS = 42
private const val AIR_HORIZONTAL_DRAG = 0.91
private const val PLAYER_HALF_WIDTH = 0.295

internal class AutoBowRayBasis(
    val ux: Double,
    val uz: Double,
    val vx: Double,
    val vy: Double,
    val vz: Double,
    val cosVelU: Double,
    val sinVelU: Double,
    val cosPitch: Double,
    val sinPitch: Double,
)

internal class AutoBowHitProbConfig(
    val regimeUncertainty: Double,
    val speedFactor: Double,
    val verticalUncertaintyScale: Double,
)

internal class AutoBowModeEnsemble(
    val xs: Array<DoubleArray>,
    val ys: Array<DoubleArray>,
    val zs: Array<DoubleArray>,
    val weights: DoubleArray,
    val basis: AutoBowRayBasis?,
    val hitConfig: AutoBowHitProbConfig?,
)

internal class AutoBowPredictedPath(
    val xs: DoubleArray,
    val ys: DoubleArray,
    val zs: DoubleArray,
    private val hitProbs: DoubleArray,
    private val ensemble: AutoBowModeEnsemble? = null,
    val applyStaticLift: Boolean = false,
    val isSneaking: Boolean = false,
    private val stillTicks: Int = 0,
) {
    val isStatic: Boolean
        get() = ensemble == null

    fun baseModePositionsAt(step: Int): Array<Vec3>? {
        val ens = ensemble ?: return null
        if (ens.xs.size < 3 || step !in 0..HORIZON_TICKS) {
            return null
        }
        return Array(3) { m -> Vec3(ens.xs[m][step], ens.ys[m][step], ens.zs[m][step]) }
    }

    fun positionAt(ticks: Double): Vec3 {
        val clamped = ticks.coerceIn(0.0, (xs.size - 1).toDouble())
        val lo = clamped.toInt().coerceAtMost(xs.size - 2)
        val frac = clamped - lo
        return Vec3(
            xs[lo] + (xs[lo + 1] - xs[lo]) * frac,
            ys[lo] + (ys[lo + 1] - ys[lo]) * frac,
            zs[lo] + (zs[lo + 1] - zs[lo]) * frac,
        )
    }

    fun hitProbabilityAt(ticks: Double): Double {
        val clamped = ticks.coerceIn(0.0, (hitProbs.size - 1).toDouble())
        val lo = clamped.toInt().coerceAtMost(hitProbs.size - 2)
        val frac = clamped - lo
        return hitProbs[lo] + (hitProbs[lo + 1] - hitProbs[lo]) * frac
    }

    fun hitProbabilityAtPoint(arrivalFeetPoint: Vec3, ticks: Double): Double {
        val ens = ensemble
        if (ens == null) {
            return AutoBowMotionPredictor.evaluateStaticHitProbability(
                aim = arrivalFeetPoint,
                pos = Vec3(xs[0], ys[0], zs[0]),
                ticks = ticks,
                stillTicks = stillTicks,
            )
        }
        val basis = ens.basis ?: return hitProbabilityAt(ticks)
        val config = ens.hitConfig ?: return hitProbabilityAt(ticks)
        val step = ticks.roundToInt().coerceIn(0, HORIZON_TICKS)
        return AutoBowMotionPredictor.evaluateHitProbability(
            aim = arrivalFeetPoint,
            ens = ens,
            basis = basis,
            config = config,
            step = step,
        )
    }

    fun visibleModeWeight(ticks: Double, isVisible: (Vec3) -> Boolean): Double {
        val ens = ensemble ?: return 1.0
        val step = ticks.roundToInt().coerceIn(0, HORIZON_TICKS)
        var visibleWeight = 0.0
        for (m in ens.weights.indices) {
            if (ens.weights[m] < 0.05) {
                continue
            }
            val pt = Vec3(ens.xs[m][step], ens.ys[m][step] + 1.15, ens.zs[m][step])
            if (isVisible(pt)) {
                visibleWeight += ens.weights[m]
            }
        }
        return visibleWeight
    }

    fun toExtrapolation(
        lead: Double,
        yOffset: Double = 0.0,
        xOffset: Double = 0.0,
        zOffset: Double = 0.0,
    ): PositionExtrapolation = PositionExtrapolation { ahead ->
        val pos = positionAt(lead + ahead)
        if (xOffset == 0.0 && yOffset == 0.0 && zOffset == 0.0) {
            pos
        } else {
            pos.add(xOffset, yOffset, zOffset)
        }
    }
}

internal object AutoBowMotionPredictor {

    private class RolloutState(
        var x: Double,
        var y: Double,
        var z: Double,
        var vx: Double,
        var vy: Double,
        var vz: Double,
        var svx: Double,
        var svz: Double,
        var fvx: Double,
        var fvz: Double,
        var yRot: Double,
        var onGround: Boolean,
        var jumpCooldown: Int,
        var enteredIsland: Boolean = false,
    )

    private class DecayModel(
        val decayTick: Double,
        val rFast: Double,
        val rSlow: Double,
        val wSlowEff: Double,
        val macroVx: Double,
        val macroVz: Double,
    )

    private class DecayInput(
        val k: AutoBowMotionKinematics,
        val vel0: Vec3,
        val align: Double,
        val speedBridge: Boolean,
        val bridgingMode: Boolean,
        val inMelee: Boolean,
        val bowDuelStrafe: Boolean,
    )

    private class SceneContext(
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
        val decay: DecayModel,
    )

    private class ModeSpec(
        val steerScale: Double,
        val decayMult: Double,
        val lateCap: Double,
        val hopDelay: Int,
        val wsScale: Double = 1.0,
        val rsCap: Double = 0.998,
    )

    private class RolloutConfig(
        val kinematics: AutoBowMotionKinematics,
        val scene: SceneContext,
        val spec: ModeSpec,
        val baseDec: Double,
        val ws: Double,
        val rf: Double,
        val rs: Double,
    )

    private class TerrainQuery(
        private val level: CollisionGetter,
        private val entity: Entity?,
    ) {
        private val mutablePos = BlockPos.MutableBlockPos()

        fun collides(x: Double, y: Double, z: Double): Boolean {
            val box = AABB(
                x - PLAYER_HALF_WIDTH,
                y + 0.01,
                z - PLAYER_HALF_WIDTH,
                x + PLAYER_HALF_WIDTH,
                y + 1.78,
                z + PLAYER_HALF_WIDTH,
            )
            return !level.noBlockCollision(entity, box)
        }

        fun isGrounded(x: Double, y: Double, z: Double): Boolean {
            val box = AABB(
                x - 0.305,
                y - 0.05,
                z - 0.305,
                x + 0.305,
                y + 0.01,
                z + 0.305,
            )
            return !level.noBlockCollision(entity, box)
        }

        fun openness5x5(x: Double, y: Double, z: Double): Int {
            val cx = floor(x).toInt()
            val cz = floor(z).toInt()
            val hiY = floor(y + 1.5).toInt()
            val loY = floor(y - 2.5).toInt()
            var count = 0
            for (dx in -2..2) {
                for (dz in -2..2) {
                    if (dx == 0 && dz == 0) {
                        continue
                    }
                    val top = columnTop(bx = cx + dx, bz = cz + dz, hiY = hiY, loY = loY, ceilingY = y + 1.5)
                    if (top.isFinite() && isHeadClear(cx + dx, floor(top + 1.2).toInt(), cz + dz)) {
                        count++
                    }
                }
            }
            return count
        }

        fun floorBelow(
            x: Double,
            y: Double,
            z: Double,
            maxDrop: Double,
            maxRise: Double,
        ): Double? {
            val minX = floor(x - PLAYER_HALF_WIDTH).toInt()
            val maxX = floor(x + PLAYER_HALF_WIDTH).toInt()
            val minZ = floor(z - PLAYER_HALF_WIDTH).toInt()
            val maxZ = floor(z + PLAYER_HALF_WIDTH).toInt()
            val hiY = floor(y + maxRise).toInt()
            val loY = floor(y - maxDrop).toInt()
            var best = Double.NEGATIVE_INFINITY

            for (bx in minX..maxX) {
                for (bz in minZ..maxZ) {
                    val colTop = columnTop(bx = bx, bz = bz, hiY = hiY, loY = loY, ceilingY = y + maxRise)
                    if (colTop > best) {
                        best = colTop
                    }
                }
            }
            return if (best.isFinite()) best else null
        }

        fun nearestFloorAround(
            x: Double,
            y: Double,
            z: Double,
            maxDrop: Double,
            maxRise: Double,
        ): Vec3? {
            val offsets = arrayOf(
                doubleArrayOf(0.55, 0.0),
                doubleArrayOf(-0.55, 0.0),
                doubleArrayOf(0.0, 0.55),
                doubleArrayOf(0.0, -0.55),
                doubleArrayOf(0.55, 0.55),
                doubleArrayOf(0.55, -0.55),
                doubleArrayOf(-0.55, 0.55),
                doubleArrayOf(-0.55, -0.55),
            )
            var bestFloor = Double.NEGATIVE_INFINITY
            var bestX = x
            var bestZ = z
            var bestDistSqr = Double.POSITIVE_INFINITY
            for (off in offsets) {
                val nx = x + off[0]
                val nz = z + off[1]
                val fl = floorBelow(x = nx, y = y, z = nz, maxDrop = maxDrop, maxRise = maxRise) ?: continue
                if (collides(nx, fl, nz)) {
                    continue
                }
                val d2 = off[0] * off[0] + off[1] * off[1]
                if (fl > bestFloor + 0.1 || (abs(fl - bestFloor) <= 0.1 && d2 < bestDistSqr)) {
                    bestFloor = fl
                    bestX = nx
                    bestZ = nz
                    bestDistSqr = d2
                }
            }
            if (!bestFloor.isFinite()) {
                return null
            }
            return Vec3(x + 0.25 * (bestX - x), bestFloor, z + 0.25 * (bestZ - z))
        }

        private fun isHeadClear(bx: Int, by: Int, bz: Int): Boolean {
            mutablePos.set(bx, by, bz)
            return level.getBlockState(mutablePos).getCollisionShape(level, mutablePos).isEmpty
        }

        private fun columnTop(bx: Int, bz: Int, hiY: Int, loY: Int, ceilingY: Double): Double {
            for (by in hiY downTo loY) {
                mutablePos.set(bx, by, bz)
                val shape = level.getBlockState(mutablePos).getCollisionShape(level, mutablePos)
                if (!shape.isEmpty) {
                    val top = by + shape.max(Direction.Axis.Y)
                    if (top <= ceilingY) {
                        return top
                    }
                }
            }
            return Double.NEGATIVE_INFINITY
        }
    }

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

        val terrain = TerrainQuery(level, entity)
        val scene = buildSceneContext(terrain, kinematics, shooterEye)
        val specs = buildModeSpecs(scene)
        val weights = buildModeWeights(scene, specs.size, immPosterior)
        val modeXs = Array(specs.size) { DoubleArray(HORIZON_TICKS + 1) }
        val modeYs = Array(specs.size) { DoubleArray(HORIZON_TICKS + 1) }
        val modeZs = Array(specs.size) { DoubleArray(HORIZON_TICKS + 1) }
        for (i in specs.indices) {
            val modePath = rollout(terrain, kinematics, scene, specs[i])
            modeXs[i] = modePath.xs
            modeYs[i] = modePath.ys
            modeZs[i] = modePath.zs
        }
        val basis = buildImpactRayBasis(
            shooterEye = shooterEye,
            targetPos = kinematics.pos,
            vx0 = scene.vx0,
            vz0 = scene.vz0,
            spd0 = scene.spd0,
        )
        val hitConfig = buildHitProbConfig(kinematics, scene)
        val ensemble = AutoBowModeEnsemble(
            xs = modeXs,
            ys = modeYs,
            zs = modeZs,
            weights = weights,
            basis = basis,
            hitConfig = hitConfig,
        )
        return bayesOptimalPath(kinematics, scene, ensemble)
    }

    fun leadTicks(kinematics: AutoBowMotionKinematics, delay: Int, pingTicks: Double): Double =
        kinematics.stats.effectiveAge + delay + pingTicks

    internal fun evaluateHitProbability(
        aim: Vec3,
        ens: AutoBowModeEnsemble,
        basis: AutoBowRayBasis,
        config: AutoBowHitProbConfig,
        step: Int,
    ): Double {
        val margin = ((step - 3) / 20.0).coerceIn(0.0, 0.30)
        val halfW = 0.30 + margin
        val halfH = 0.90 * basis.cosPitch + 0.30 * basis.sinPitch + margin
        val sigAlong = (0.14 + 0.055 * step * config.speedFactor) * config.regimeUncertainty
        val sigCross = (0.14 + 0.024 * step * config.speedFactor) * config.regimeUncertainty
        val sigH = hypot(sigAlong * basis.cosVelU, sigCross * basis.sinVelU) + 0.008 * step
        val sigV = (0.20 + 0.026 * step) * config.verticalUncertaintyScale + 0.008 * step
        var prob = 0.0
        for (m in ens.weights.indices) {
            if (ens.weights[m] < 1.0E-4) {
                continue
            }
            val dx = aim.x - ens.xs[m][step]
            val dy = aim.y - ens.ys[m][step]
            val dz = aim.z - ens.zs[m][step]
            val dh = dx * basis.ux + dz * basis.uz
            val dv = dx * basis.vx + dy * basis.vy + dz * basis.vz
            prob += ens.weights[m] * boxGaussianProb(dh, halfW, sigH) * boxGaussianProb(dv, halfH, sigV)
        }
        return prob
    }

    internal fun evaluateStaticHitProbability(
        aim: Vec3,
        pos: Vec3,
        ticks: Double,
        stillTicks: Int = 24,
    ): Double {
        val u = ticks.coerceIn(0.0, HORIZON_TICKS.toDouble())
        val dh = hypot(aim.x - pos.x, aim.z - pos.z)
        val dv = abs(aim.y - pos.y)
        val margin = ((u - 3.0) / 20.0).coerceIn(0.0, 0.30)
        val halfW = 0.30 + margin
        val halfH = 0.90 + margin
        val driftSlope = when {
            stillTicks >= 24 -> 0.013
            stillTicks >= 10 -> 0.017
            else -> 0.023
        }
        val sigH = 0.13 + driftSlope * u
        val sigV = 0.18 + 0.018 * u
        return boxGaussianProb(dh, halfW, sigH) * boxGaussianProb(dv, halfH, sigV)
    }

    internal fun requiredHitProbability(dist: Double, overheld: Int): Double {
        val baseProb = when {
            dist >= 45.0 -> 0.72
            dist >= 38.0 -> 0.56
            dist >= 25.0 -> 0.46
            dist >= 16.0 -> 0.38
            dist >= 8.0 -> 0.42
            else -> return 0.0
        }
        val floor = when {
            dist >= 45.0 -> 0.62
            dist >= 38.0 -> 0.44
            else -> 0.30
        }
        return if (overheld < 10) {
            maxOf(floor, baseProb - 0.020 * overheld)
        } else {
            floor
        }
    }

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
        terrain: TerrainQuery,
        k: AutoBowMotionKinematics,
        shooterEye: Vec3,
    ): SceneContext {
        val yawRad = Math.toRadians(k.yRot)
        val lookX = -sin(yawRad)
        val lookZ = cos(yawRad)
        val rawSpd = hypot(k.vx, k.vz)
        val align = if (rawSpd > 0.02) (k.vx * lookX + k.vz * lookZ) / rawSpd else 1.0
        val speedBridge = k.xRot > 48.0 && align < -0.35 && rawSpd > 0.03
        val useAvg = speedBridge && hypot(k.context.avg10Vx, k.context.avg10Vz) > 0.04
        val vx0 = if (useAvg) 0.45 * k.vx + 0.55 * k.context.avg10Vx else k.vx
        val vz0 = if (useAvg) 0.45 * k.vz + 0.55 * k.context.avg10Vz else k.vz
        val spd0 = hypot(vx0, vz0)

        val openness = terrain.openness5x5(k.pos.x, k.pos.y, k.pos.z)
        val isBridge = openness <= 9
        val isIsland = openness >= 18
        val isConfined = k.context.confRadius40 < 2.8 && !speedBridge
        val inMelee = k.context.nearestOtherDist < 6.0
        val bridgingMode = (k.isSneaking || k.context.isBridging || speedBridge) && align < -0.25
        val bowDuelStrafe = isBowDuelStrafe(k = k, shooterEye = shooterEye, lookX = lookX, lookZ = lookZ, spd0 = spd0)
        val decay = buildDecayModel(
            DecayInput(
                k = k, vel0 = Vec3(vx0, 0.0, vz0), align = align, speedBridge = speedBridge,
                bridgingMode = bridgingMode, inMelee = inMelee, bowDuelStrafe = bowDuelStrafe,
            )
        )
        val hopWeight = computeHopWeight(
            k = k, spd0 = spd0, align = align, bridgingMode = bridgingMode, inMelee = inMelee,
        )
        val steadyRunner = k.stats.straightness > 0.96 && k.stats.reversalCount == 0 &&
            k.dyaw4Abs < 10.0 && !isConfined && !isIsland
        val sprintJumpBurst = k.isSprinting && align > 0.72 && k.stats.straightness > 0.85 &&
            !inMelee && (k.stats.jumpCount >= 1 || !k.onGround)
        val deepFalling = !k.onGround && k.vy < -0.32 &&
            terrain.floorBelow(x = k.pos.x, y = k.pos.y, z = k.pos.z, maxDrop = 3.5, maxRise = 0.2) == null

        return SceneContext(
            vx0 = vx0, vz0 = vz0, spd0 = spd0, align = align,
            isBridge = isBridge, isIsland = isIsland, isConfined = isConfined, inMelee = inMelee,
            bridgingMode = bridgingMode,
            isAdad = k.stats.reversalCount >= 2 && k.stats.straightness < 0.58 && !speedBridge,
            steadyRunner = steadyRunner,
            chaseActive = isChaseActive(k, lookX, lookZ, spd0),
            sprintJumpBurst = sprintJumpBurst, deepFalling = deepFalling,
            accelTarget = computeAccelTarget(k, align, spd0),
            climbRate = if (k.context.climbRate > 0.045) minOf(0.18, k.context.climbRate) else 0.0,
            hopWeight = hopWeight, decay = decay,
        )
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

    private fun buildDecayModel(input: DecayInput): DecayModel {
        val k = input.k
        val avgSpd = hypot(k.context.avg10Vx, k.context.avg10Vz)
        val (p12Est, decayTick) = computePersistenceAndDecay(input)
        val blendMacro = input.align > 0.65 && k.stats.straightness > 0.75 && avgSpd > 0.04 && !input.inMelee
        val vmx = if (blendMacro) 0.72 * input.vel0.x + 0.28 * k.context.avg10Vx else input.vel0.x
        val vmz = if (blendMacro) 0.72 * input.vel0.z + 0.28 * k.context.avg10Vz else input.vel0.z
        val rFast = exp(-1.0 / 5.0)
        val rSlow = maxOf(exp(-1.0 / 36.0), decayTick)
        val f12 = (1.0 - rFast.pow(12)) / (12.0 * (1.0 - rFast))
        val s12 = (1.0 - rSlow.pow(12)) / (12.0 * (1.0 - rSlow))
        var wSlowEff = ((p12Est - f12) / maxOf(1.0E-6, s12 - f12)).coerceIn(0.0, 1.0)
        val st = k.stats.straightness
        val straightBoost = st > 0.92 && input.align > 0.80 && k.stats.reversalCount == 0 && !input.inMelee
        if (straightBoost) {
            wSlowEff = maxOf(wSlowEff, minOf(0.98, 0.60 + 0.36 * st * st))
        } else if (k.stats.reversalCount >= 2 || st < 0.65) {
            wSlowEff *= 0.45
        }
        return DecayModel(
            decayTick = decayTick,
            rFast = rFast,
            rSlow = rSlow,
            wSlowEff = wSlowEff,
            macroVx = vmx,
            macroVz = vmz,
        )
    }

    private fun buildModeSpecs(scene: SceneContext): List<ModeSpec> {
        val specs = ArrayList<ModeSpec>(5)
        specs.add(ModeSpec(steerScale = 1.0, decayMult = 1.0, lateCap = 1.0, hopDelay = -1))
        specs.add(
            ModeSpec(
                steerScale = 0.35,
                decayMult = if (scene.steadyRunner) 1.45 else 1.60,
                lateCap = if (scene.steadyRunner) 1.0 else 0.88,
                hopDelay = -1,
            )
        )
        specs.add(ModeSpec(steerScale = 1.50, decayMult = 0.65, lateCap = 1.0, hopDelay = -1))
        if (scene.hopWeight > 0.05) {
            specs.add(
                ModeSpec(
                    steerScale = 1.0,
                    decayMult = if (scene.inMelee) 0.95 else 0.90,
                    lateCap = 1.0,
                    hopDelay = 0,
                )
            )
            if (scene.inMelee) {
                specs.add(ModeSpec(steerScale = 1.0, decayMult = 0.98, lateCap = 1.0, hopDelay = 4))
            }
        }
        return specs
    }

    private fun buildModeWeights(
        scene: SceneContext,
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

    private fun buildHitProbConfig(k: AutoBowMotionKinematics, scene: SceneContext): AutoBowHitProbConfig {
        var regU = when {
            scene.isBridge && k.stats.straightness > 0.90 && k.stats.reversalCount == 0 -> 0.72
            scene.isConfined || scene.isIsland -> 1.15
            else -> 1.0
        }
        if (k.dyaw4Abs > 22.0) {
            regU *= 1.30
        }
        if (k.stats.reversalCount >= 2) {
            regU *= 1.45
        } else if (k.stats.reversalCount == 1) {
            regU *= 1.20
        }
        if (k.context.nearestOtherDist < 5.5) {
            regU *= 1.25
        }
        if (k.isUsingItem && k.onGround) {
            regU *= 0.80
        }
        val vertical = if (!k.onGround || k.stats.jumpCount >= 1 || k.context.airFraction40 > 0.15) 1.25 else 0.85
        return AutoBowHitProbConfig(
            regimeUncertainty = regU,
            speedFactor = (scene.spd0 / 0.24).coerceIn(0.35, 1.35),
            verticalUncertaintyScale = vertical,
        )
    }

    private fun computeAccelTarget(k: AutoBowMotionKinematics, align: Double, spd0: Double): Double {
        val accelerating = k.onGround &&
            !k.isSneaking &&
            !k.isUsingItem &&
            !k.isInSlowMedium &&
            align > 0.75 &&
            k.stats.accelRatio > 1.15 &&
            spd0 in 0.06..0.25
        return when {
            !accelerating -> 0.0
            k.isSprinting -> 0.28
            else -> 0.215
        }
    }

    private fun computePersistenceAndDecay(input: DecayInput): Pair<Double, Double> {
        val k = input.k
        var tau = baseTau(input)
        if (k.dyaw4Abs > 20.0) {
            val turnFactor = maxOf(0.35, 1.0 - (k.dyaw4Abs - 20.0) / 80.0)
            tau = minOf(tau, 11.0 / maxOf(0.4, turnFactor))
        }
        if (k.stats.reversalCount >= 2) {
            tau = minOf(tau, 4.5)
        } else if (k.stats.reversalCount == 1) {
            tau *= 0.72
        }
        val inMelee = k.context.nearestOtherDist < 5.5
        if (inMelee) {
            tau = minOf(tau, 9.0)
        }
        if (isStraightRun(input, inMelee)) {
            tau = maxOf(tau, 55.0)
        } else if (k.stats.straightness < 0.70) {
            tau = minOf(tau, 7.5)
        }
        if (k.onGround && k.stats.accelRatio < 0.62 && !input.speedBridge) {
            tau = minOf(tau, 6.5)
        }
        val skipHistory = input.align < -0.35 && !input.bridgingMode && !k.isSneaking && !input.bowDuelStrafe
        return blendOnlineDecay(k, tau, skipHistory)
    }

    private fun baseTau(input: DecayInput): Double {
        val k = input.k
        return when {
            k.isInSlowMedium -> 8.0
            k.isUsingItem && k.onGround -> 5.0
            input.speedBridge -> 20.0
            k.isSneaking -> if (input.align < -0.3) 10.0 else 7.0
            input.align < -0.35 -> if (input.bowDuelStrafe) 8.0 else 2.5
            abs(input.align) <= 0.35 -> if (input.bowDuelStrafe) 5.5 else 4.0
            input.align > 0.75 -> 36.0
            else -> 16.0
        }
    }

    private fun isStraightRun(input: DecayInput, inMelee: Boolean): Boolean {
        val k = input.k
        return k.stats.straightness > 0.94 &&
            input.align > 0.80 &&
            k.stats.reversalCount == 0 &&
            k.dyaw4Abs < 14.0 &&
            !inMelee &&
            !k.isInSlowMedium
    }

    private fun blendOnlineDecay(
        k: AutoBowMotionKinematics,
        tau: Double,
        skipHistory: Boolean,
    ): Pair<Double, Double> {
        val prior12 = (tau / 12.0) * (1.0 - exp(-12.0 / tau))
        val norm12 = 16.0 * (0.25 * 12.0) * (0.25 * 12.0)
        val est12 = if (skipHistory) {
            prior12.coerceIn(0.18, 1.04)
        } else {
            ((k.stats.persistence12Num + prior12 * norm12) / (k.stats.persistence12Den + norm12)).coerceIn(0.18, 1.04)
        }
        if (est12 >= 0.965) {
            return est12 to 0.997
        }
        var lo = 0.62
        var hi = 0.998
        repeat(8) {
            val mid = 0.5 * (lo + hi)
            if ((1.0 - mid.pow(12)) / (12.0 * (1.0 - mid)) < est12) {
                lo = mid
            } else {
                hi = mid
            }
        }
        return est12 to 0.5 * (lo + hi)
    }

    private fun computeHopWeight(
        k: AutoBowMotionKinematics,
        spd0: Double,
        align: Double,
        bridgingMode: Boolean,
        inMelee: Boolean,
    ): Double {
        if (bridgingMode || k.isSneaking || k.isInSlowMedium || k.context.isHurt) {
            return 0.0
        }
        if (k.isUsingItem && k.onGround) {
            return 0.0
        }
        val airFrac = k.context.airFraction40
        var hop = when {
            k.stats.jumpCount >= 2 && spd0 > 0.10 -> 0.78
            !k.onGround && spd0 > 0.10 -> 0.65
            k.stats.jumpCount == 1 && spd0 > 0.12 -> 0.55
            airFrac > 0.12 -> minOf(0.82, 0.25 + 0.95 * airFrac)
            inMelee -> 0.65
            k.isSprinting && spd0 > 0.22 && align > 0.75 && k.context.historyLength >= 20 && airFrac > 0.0 -> 0.30
            else -> 0.0
        }
        if (inMelee) {
            hop = maxOf(hop, 0.68)
        }
        return hop
    }

    private fun rollout(
        terrain: TerrainQuery,
        k: AutoBowMotionKinematics,
        scene: SceneContext,
        spec: ModeSpec,
    ): AutoBowPredictedPath {
        val xs = DoubleArray(HORIZON_TICKS + 1)
        val ys = DoubleArray(HORIZON_TICKS + 1)
        val zs = DoubleArray(HORIZON_TICKS + 1)
        val d = scene.decay
        val config = RolloutConfig(
            kinematics = k,
            scene = scene,
            spec = spec,
            baseDec = d.decayTick.pow(spec.decayMult).coerceIn(0.58, 0.998),
            ws = (d.wSlowEff.pow(spec.decayMult) * spec.wsScale).coerceIn(0.0, 0.99),
            rf = d.rFast.pow(spec.decayMult).coerceIn(0.55, 0.96),
            rs = d.rSlow.pow(0.65 + 0.35 * spec.decayMult).coerceIn(0.75, spec.rsCap),
        )
        val state = initialRolloutState(terrain, k, scene, config)
        xs[0] = state.x
        ys[0] = state.y
        zs[0] = state.z
        for (step in 1..HORIZON_TICKS) {
            advanceStep(terrain, state, config, step)
            xs[step] = state.x
            ys[step] = state.y
            zs[step] = state.z
        }
        return AutoBowPredictedPath(xs, ys, zs, DoubleArray(0))
    }

    private fun initialRolloutState(
        terrain: TerrainQuery,
        k: AutoBowMotionKinematics,
        scene: SceneContext,
        config: RolloutConfig,
    ): RolloutState {
        var onGround = k.onGround
        var vy = k.vy
        if (!k.isInSlowMedium) {
            if (abs(vy) < 0.05 && terrain.isGrounded(k.pos.x, k.pos.y, k.pos.z)) {
                onGround = true
                vy = 0.0
            } else if (!terrain.isGrounded(k.pos.x, k.pos.y, k.pos.z) &&
                abs(vy) < 0.01 &&
                !k.isSneaking &&
                k.stats.recentYDisp4 >= 0.08
            ) {
                onGround = false
            }
        }
        val svx = scene.decay.macroVx * config.ws
        val svz = scene.decay.macroVz * config.ws
        return RolloutState(
            x = k.pos.x,
            y = k.pos.y,
            z = k.pos.z,
            vx = scene.vx0,
            vy = vy,
            vz = scene.vz0,
            svx = svx,
            svz = svz,
            fvx = scene.vx0 - svx,
            fvz = scene.vz0 - svz,
            yRot = k.yRot,
            onGround = onGround,
            jumpCooldown = if (config.spec.hopDelay >= 0) config.spec.hopDelay else 999,
        )
    }

    private fun advanceStep(
        terrain: TerrainQuery,
        s: RolloutState,
        c: RolloutConfig,
        step: Int,
    ) {
        if (c.kinematics.isInSlowMedium) {
            advanceSlowMedium(terrain, s)
            return
        }
        applyYawSteering(s, c, step)
        updateHorizontalVelocity(s, c, step)
        if (c.scene.chaseActive) {
            applyOpponentChase(s, c, step)
        }
        if (step >= 2) {
            applyCorridorLookAhead(terrain, s, c)
        }
        applyPeriodicHop(s, c)
        advanceHorizontal(terrain, s, c, step)
        if (!s.onGround) {
            advanceVerticalAir(terrain, s, c)
        }
    }

    private fun syncComponents(s: RolloutState, ws: Double) {
        s.svx = s.vx * ws
        s.svz = s.vz * ws
        s.fvx = s.vx - s.svx
        s.fvz = s.vz - s.svz
    }

    private fun advanceSlowMedium(terrain: TerrainQuery, s: RolloutState) {
        s.vx *= 0.86
        s.vy *= 0.86
        s.vz *= 0.86
        val nx = s.x + s.vx
        val ny = s.y + s.vy
        val nz = s.z + s.vz
        if (!terrain.collides(nx, ny, nz)) {
            s.x = nx
            s.y = ny
            s.z = nz
        } else {
            s.vx *= 0.3
            s.vy *= 0.3
            s.vz *= 0.3
        }
    }

    private fun applyYawSteering(s: RolloutState, c: RolloutConfig, step: Int) {
        val spd = hypot(s.vx, s.vz)
        if (spd <= 0.04 || c.scene.align <= 0.30 || c.scene.bridgingMode) {
            return
        }
        s.yRot += c.kinematics.omega * 0.72.pow(step) * 0.45 * c.spec.steerScale
        val headingDeg = Math.toDegrees(atan2(-s.vx, s.vz))
        val deltaDeg = Mth.wrapDegrees((s.yRot - headingDeg).toFloat()).toDouble()
        if (abs(deltaDeg) < 85.0) {
            val alpha = minOf(0.45, 0.18 * c.spec.steerScale * (if (s.onGround) 1.0 else 0.22))
            val newRad = Math.toRadians(headingDeg + deltaDeg * alpha)
            s.vx = -sin(newRad) * spd
            s.vz = cos(newRad) * spd
            val slowSpd = hypot(s.svx, s.svz)
            if (slowSpd > 1.0E-4) {
                s.svx = -sin(newRad) * slowSpd
                s.svz = cos(newRad) * slowSpd
                s.fvx = s.vx - s.svx
                s.fvz = s.vz - s.svz
            }
        }
    }

    private fun updateHorizontalVelocity(s: RolloutState, c: RolloutConfig, step: Int) {
        val spd = hypot(s.vx, s.vz)
        if (!s.onGround) {
            updateAirHorizontal(s, c, spd)
            return
        }
        val target = c.scene.accelTarget
        if (target > 0.0 && step <= 4 && spd > 0.03 && spd < target) {
            val scale = (0.546 * spd + 0.454 * target) / spd
            s.vx *= scale
            s.vz *= scale
            s.svx *= scale
            s.svz *= scale
            return
        }
        s.fvx *= c.rf
        s.fvz *= c.rf
        s.svx *= c.rs
        s.svz *= c.rs
        if (step >= 7 && c.spec.lateCap < 1.0) {
            s.svx *= c.spec.lateCap
            s.svz *= c.spec.lateCap
        }
        if (s.enteredIsland && step >= 6) {
            s.svx *= 0.94
            s.svz *= 0.94
        }
        s.vx = s.fvx + s.svx
        s.vz = s.fvz + s.svz
        if (c.scene.isAdad && step >= 3) {
            s.vx += (c.kinematics.context.meanX24 - s.x) * 0.06
            s.vz += (c.kinematics.context.meanZ24 - s.z) * 0.06
        }
    }

    private fun updateAirHorizontal(s: RolloutState, c: RolloutConfig, spd: Double) {
        if (spd > 0.04) {
            val airAccel = (if (c.kinematics.isSprinting) 0.0255 else 0.020) * c.baseDec.pow(3)
            val ax: Double
            val az: Double
            if (c.scene.align > 0.4) {
                val rad = Math.toRadians(s.yRot)
                ax = -sin(rad) * airAccel
                az = cos(rad) * airAccel
            } else {
                ax = (s.vx / spd) * airAccel * 0.7
                az = (s.vz / spd) * airAccel * 0.7
            }
            s.vx = s.vx * AIR_HORIZONTAL_DRAG + ax
            s.vz = s.vz * AIR_HORIZONTAL_DRAG + az
        } else {
            s.vx *= AIR_HORIZONTAL_DRAG
            s.vz *= AIR_HORIZONTAL_DRAG
        }
        syncComponents(s, c.ws)
    }

    private fun applyOpponentChase(s: RolloutState, c: RolloutConfig, step: Int) {
        val other = c.kinematics.context.nearestOther ?: return
        val oppT = minOf(12.0, step * 0.55)
        val ox = other.pos.x + other.vx * oppT
        val oz = other.pos.z + other.vz * oppT
        val rx = ox - s.x
        val rz = oz - s.z
        val dist = hypot(rx, rz)
        if (dist <= 2.2) {
            return
        }
        val ux = rx / dist
        val uz = rz / dist
        val vToward = s.vx * ux + s.vz * uz
        val wantV = minOf(0.25, 0.065 * (dist - 2.1))
        if (vToward >= wantV) {
            return
        }
        val gain = 0.095 * (if (s.onGround) 1.0 else 0.55) * 0.94.pow(step)
        val dv = minOf(0.085, (wantV - vToward) * gain * 3.5)
        s.vx += ux * dv
        s.vz += uz * dv
        s.svx += ux * dv * c.ws
        s.svz += uz * dv * c.ws
        s.fvx = s.vx - s.svx
        s.fvz = s.vz - s.svz
    }

    private fun applyCorridorLookAhead(terrain: TerrainQuery, s: RolloutState, c: RolloutConfig) {
        val spd = hypot(s.vx, s.vz)
        if (!s.onGround || c.scene.bridgingMode || spd <= 0.10 || c.scene.align <= 0.35) {
            return
        }
        val ux = s.vx / spd
        val uz = s.vz / spd
        val px = s.x + ux * 1.6
        val pz = s.z + uz * 1.6
        val blocked = terrain.collides(px, s.y, pz) ||
            terrain.floorBelow(x = px, y = s.y, z = pz, maxDrop = 2.5, maxRise = 1.15) == null
        if (!blocked) {
            return
        }
        val baseRad = atan2(-s.vx, s.vz)
        val lookRad = Math.toRadians(s.yRot)
        val offsets = doubleArrayOf(-30.0, 30.0, -55.0, 55.0, -85.0, 85.0)
        var bestScore = Double.NEGATIVE_INFINITY
        var bestX = 0.0
        var bestZ = 0.0
        for (offsetDeg in offsets) {
            val rad = baseRad + Math.toRadians(offsetDeg)
            val cx = -sin(rad)
            val cz = cos(rad)
            val tx = s.x + cx * 1.6
            val tz = s.z + cz * 1.6
            if (!terrain.collides(tx, s.y, tz) &&
                terrain.floorBelow(x = tx, y = s.y, z = tz, maxDrop = 2.0, maxRise = 1.0) != null
            ) {
                val score = cos(rad - lookRad) * 0.65 + cos(Math.toRadians(offsetDeg)) * 0.45
                if (score > bestScore) {
                    bestScore = score
                    bestX = cx
                    bestZ = cz
                }
            }
        }
        if (bestScore.isFinite()) {
            s.vx = (0.74 * ux + 0.26 * bestX) * spd
            s.vz = (0.74 * uz + 0.26 * bestZ) * spd
        } else {
            s.vx *= 0.72
            s.vz *= 0.72
            syncComponents(s, c.ws)
        }
    }

    private fun applyPeriodicHop(s: RolloutState, c: RolloutConfig) {
        val canHop = c.spec.hopDelay >= 0 &&
            s.onGround &&
            s.jumpCooldown <= 0 &&
            (hypot(s.vx, s.vz) > 0.14 || c.scene.inMelee)
        if (canHop && (c.scene.align > 0.55 || c.scene.inMelee || c.kinematics.context.airFraction40 > 0.20)) {
            s.vy = LivingEntity.BASE_JUMP_POWER.toDouble()
            s.onGround = false
            s.jumpCooldown = 11
            if (c.scene.sprintJumpBurst) {
                val rad = Math.toRadians(s.yRot)
                s.vx += -sin(rad) * 0.12
                s.vz += cos(rad) * 0.12
            }
        } else if (s.jumpCooldown > 0) {
            s.jumpCooldown--
        }
    }

    private fun advanceHorizontal(terrain: TerrainQuery, s: RolloutState, c: RolloutConfig, step: Int) {
        var nx = s.x + s.vx
        var nz = s.z + s.vz
        val spd = hypot(s.vx, s.vz)

        if (s.onGround && !c.scene.bridgingMode && spd > 0.08) {
            val centered = centerOnNarrowBridge(
                terrain = terrain, s = s, c = c, nx = nx, nz = nz, spd = spd, step = step,
            )
            nx = centered.first
            nz = centered.second
        }
        if (s.onGround && !c.scene.bridgingMode && spd > 0.14 && c.scene.align > 0.45) {
            anticipateLedgeJump(terrain, s, spd)
        }
        if (terrain.collides(nx, s.y, nz)) {
            handleWallOrStep(terrain = terrain, s = s, c = c, nx = nx, nz = nz)
            return
        }
        if (s.onGround && !c.scene.bridgingMode && spd > 0.04) {
            advanceGroundedOpen(terrain = terrain, s = s, c = c, nx = nx, nz = nz)
            return
        }
        s.x = nx
        s.z = nz
        if (c.scene.bridgingMode) {
            s.onGround = true
            s.vy = 0.0
            if (c.scene.climbRate > 0.0) {
                s.y += c.scene.climbRate * 0.93.pow(step)
            }
        }
    }

    private fun centerOnNarrowBridge(
        terrain: TerrainQuery,
        s: RolloutState,
        c: RolloutConfig,
        nx: Double,
        nz: Double,
        spd: Double,
        step: Int,
    ): Pair<Double, Double> {
        val leftX = -s.vz / spd
        val leftZ = s.vx / spd
        val hasLeft = terrain.floorBelow(x = nx + leftX, y = s.y, z = nz + leftZ, maxDrop = 2.0, maxRise = 0.6) != null
        val hasRight = terrain.floorBelow(
            x = nx - leftX,
            y = s.y,
            z = nz - leftZ,
            maxDrop = 2.0,
            maxRise = 0.6,
        ) != null
        if (!hasLeft && !hasRight &&
            terrain.floorBelow(x = nx, y = s.y, z = nz, maxDrop = 1.5, maxRise = 0.6) != null
        ) {
            val lat = (floor(nx) + 0.5 - nx) * leftX + (floor(nz) + 0.5 - nz) * leftZ
            return (nx + leftX * lat * 0.35) to (nz + leftZ * lat * 0.35)
        }
        if (c.scene.isBridge && !s.enteredIsland && hasLeft && hasRight && step >= 4) {
            val hasLeft2 = terrain.floorBelow(
                x = nx + leftX * 2.0,
                y = s.y,
                z = nz + leftZ * 2.0,
                maxDrop = 2.0,
                maxRise = 0.6,
            ) != null
            val hasRight2 = terrain.floorBelow(
                x = nx - leftX * 2.0,
                y = s.y,
                z = nz - leftZ * 2.0,
                maxDrop = 2.0,
                maxRise = 0.6,
            ) != null
            if (hasLeft2 && hasRight2) {
                s.enteredIsland = true
            }
        }
        return nx to nz
    }

    private fun anticipateLedgeJump(terrain: TerrainQuery, s: RolloutState, spd: Double) {
        val lx = s.x + (s.vx / spd) * 0.75
        val lz = s.z + (s.vz / spd) * 0.75
        if (!terrain.collides(lx, s.y, lz)) {
            return
        }
        val stepTop = terrain.floorBelow(x = lx, y = s.y + 0.55, z = lz, maxDrop = 0.6, maxRise = 0.75)
        if (stepTop != null && stepTop - s.y in 0.62..1.25 && !terrain.collides(lx, stepTop, lz)) {
            s.vy = LivingEntity.BASE_JUMP_POWER.toDouble()
            s.onGround = false
        }
    }

    private fun advanceGroundedOpen(
        terrain: TerrainQuery,
        s: RolloutState,
        c: RolloutConfig,
        nx: Double,
        nz: Double,
    ) {
        val floorNext = terrain.floorBelow(x = nx, y = s.y, z = nz, maxDrop = 2.5, maxRise = 0.65)
        if (floorNext == null) {
            handleVoidEdge(terrain = terrain, s = s, c = c, nx = nx, nz = nz)
            return
        }
        s.x = nx
        s.z = nz
        if (floorNext in (s.y - 0.62)..(s.y + 0.62)) {
            s.y = floorNext
            s.vy = 0.0
            s.onGround = true
        } else if (floorNext < s.y - 0.62) {
            s.onGround = false
        }
    }

    private fun handleWallOrStep(
        terrain: TerrainQuery,
        s: RolloutState,
        c: RolloutConfig,
        nx: Double,
        nz: Double,
    ) {
        val stepTop = terrain.floorBelow(x = nx, y = s.y + 0.55, z = nz, maxDrop = 0.6, maxRise = 0.65)
        if (stepTop != null && stepTop - s.y <= 0.62 && !terrain.collides(nx, stepTop, nz)) {
            s.x = nx
            s.y = stepTop
            s.z = nz
            s.onGround = true
            s.vy = 0.0
            return
        }
        if (stepTop != null && stepTop - s.y <= 1.25 && !terrain.collides(nx, stepTop, nz) && c.scene.align > 0.25) {
            s.x = nx
            s.z = nz
            if (s.onGround) {
                s.vy = LivingEntity.BASE_JUMP_POWER.toDouble()
                s.onGround = false
            }
            s.y = minOf(stepTop, s.y + maxOf(0.30, s.vy))
            return
        }
        val canX = !terrain.collides(nx, s.y, s.z)
        val canZ = !terrain.collides(s.x, s.y, nz)
        when {
            canX && !canZ -> {
                s.x = nx
                s.vz = 0.0
                s.vx *= 0.75
            }
            canZ && !canX -> {
                s.z = nz
                s.vx = 0.0
                s.vz *= 0.75
            }
            else -> {
                s.vx *= 0.2
                s.vz *= 0.2
            }
        }
        syncComponents(s, c.ws)
    }

    private fun handleVoidEdge(
        terrain: TerrainQuery,
        s: RolloutState,
        c: RolloutConfig,
        nx: Double,
        nz: Double,
    ) {
        val spd = hypot(s.vx, s.vz)
        val ux = s.vx / spd
        val uz = s.vz / spd
        if (spd > 0.16 && c.scene.align > 0.4 && hasLandingAcrossGap(terrain, s, ux, uz)) {
            s.x = nx
            s.z = nz
            s.vy = LivingEntity.BASE_JUMP_POWER.toDouble()
            s.onGround = false
            return
        }
        val redirected = findBridgeTurn(terrain, s, spd)
        if (redirected != null) {
            s.vx = redirected.first * spd * 0.85
            s.vz = redirected.second * spd * 0.85
            s.x += s.vx
            s.z += s.vz
        } else {
            s.vx *= 0.15
            s.vz *= 0.15
        }
        syncComponents(s, c.ws)
    }

    private fun hasLandingAcrossGap(
        terrain: TerrainQuery,
        s: RolloutState,
        ux: Double,
        uz: Double,
    ): Boolean {
        for (dist in 2..4) {
            val found = terrain.floorBelow(
                x = s.x + ux * dist,
                y = s.y + 0.5,
                z = s.z + uz * dist,
                maxDrop = 2.5,
                maxRise = 0.6,
            )
            if (found != null) {
                return true
            }
        }
        return false
    }

    private fun findBridgeTurn(terrain: TerrainQuery, s: RolloutState, spd: Double): Pair<Double, Double>? {
        val baseRad = atan2(-s.vx, s.vz)
        val lookRad = Math.toRadians(s.yRot)
        val offsets = doubleArrayOf(-25.0, 25.0, -50.0, 50.0, -85.0, 85.0)
        var bestScore = Double.NEGATIVE_INFINITY
        var bestDir: Pair<Double, Double>? = null
        val step1 = maxOf(spd, 0.35)

        for (offsetDeg in offsets) {
            val rad = baseRad + Math.toRadians(offsetDeg)
            val cx = -sin(rad)
            val cz = cos(rad)
            val tx1 = s.x + cx * step1
            val tz1 = s.z + cz * step1
            val tx2 = s.x + cx * 0.9
            val tz2 = s.z + cz * 0.9
            val walkable = terrain.floorBelow(x = tx1, y = s.y, z = tz1, maxDrop = 1.5, maxRise = 0.6) != null &&
                terrain.floorBelow(x = tx2, y = s.y, z = tz2, maxDrop = 1.5, maxRise = 0.6) != null &&
                !terrain.collides(tx1, s.y, tz1)
            if (walkable) {
                val score = cos(rad - lookRad) * 0.7 + cos(Math.toRadians(offsetDeg)) * 0.5
                if (score > bestScore) {
                    bestScore = score
                    bestDir = cx to cz
                }
            }
        }
        return bestDir
    }

    private fun advanceVerticalAir(terrain: TerrainQuery, s: RolloutState, c: RolloutConfig) {
        val gravity = LivingEntity.DEFAULT_BASE_GRAVITY
        val ny = s.y + s.vy
        if (s.vy > 0.0 && terrain.collides(s.x, ny, s.z)) {
            s.vy = 0.0
            return
        }
        if (s.vy <= 0.0) {
            val floor = terrain.floorBelow(
                x = s.x,
                y = s.y,
                z = s.z,
                maxDrop = maxOf(0.4, -s.vy + 0.15),
                maxRise = 0.1,
            )
            if (floor != null && ny <= floor + 0.02) {
                s.y = floor
                s.vy = 0.0
                s.onGround = true
                if (c.spec.hopDelay >= 0) {
                    s.jumpCooldown = 0
                }
                return
            }
            if (!c.scene.deepFalling &&
                ny <= c.kinematics.pos.y + 0.05 &&
                terrain.floorBelow(x = s.x, y = s.y, z = s.z, maxDrop = 4.5, maxRise = 0.1) == null
            ) {
                val safe = terrain.nearestFloorAround(
                    x = s.x,
                    y = c.kinematics.pos.y + 0.3,
                    z = s.z,
                    maxDrop = 0.9,
                    maxRise = 0.25,
                )
                if (safe != null) {
                    s.x = safe.x
                    s.y = safe.y
                    s.z = safe.z
                    s.vy = 0.0
                    s.onGround = true
                    if (c.spec.hopDelay >= 0) {
                        s.jumpCooldown = 0
                    }
                    return
                }
            }
        }
        s.y = ny
        s.vy = (s.vy - gravity) * AIR_VERTICAL_DRAG
    }

    private fun buildImpactRayBasis(
        shooterEye: Vec3,
        targetPos: Vec3,
        vx0: Double,
        vz0: Double,
        spd0: Double,
    ): AutoBowRayBasis? {
        val dx = targetPos.x - shooterEye.x
        val dy = targetPos.y + 0.9 - (shooterEye.y - 0.1)
        val dz = targetPos.z - shooterEye.z
        val dist = sqrt(dx * dx + dy * dy + dz * dz)
        if (dist < 0.8) {
            return null
        }
        val bow = TrajectoryInfo.BOW_FULL_PULL
        val drag = bow.drag
        val gravity = bow.gravity
        val t = (dist / 2.75).coerceIn(1.0, HORIZON_TICKS.toDouble())
        val rt = drag.pow(t)
        val oneMinusDrag = 1.0 - drag
        val reach = (1.0 - rt) / oneMinusDrag
        val drop = gravity * (t - reach) / oneMinusDrag
        val ivx = rt * (dx / reach)
        val ivy = rt * ((dy + drop) / reach) - gravity * reach
        val ivz = rt * (dz / reach)
        val norm = sqrt(ivx * ivx + ivy * ivy + ivz * ivz)
        if (norm < 1.0E-6) {
            return null
        }
        val rx = ivx / norm
        val ry = ivy / norm
        val rz = ivz / norm
        val uh = hypot(rx, rz)
        val ux = if (uh > 1.0E-4) -rz / uh else 1.0
        val uz = if (uh > 1.0E-4) rx / uh else 0.0
        val uvx = if (spd0 > 0.02) vx0 / spd0 else 1.0
        val uvz = if (spd0 > 0.02) vz0 / spd0 else 0.0
        val cosVelU = abs(uvx * ux + uvz * uz)
        val sinVelU = sqrt((1.0 - cosVelU * cosVelU).coerceAtLeast(0.0))
        return AutoBowRayBasis(
            ux = ux,
            uz = uz,
            vx = -ry * uz,
            vy = rx * uz - rz * ux,
            vz = ry * ux,
            cosVelU = cosVelU,
            sinVelU = sinVelU,
            cosPitch = uh,
            sinPitch = abs(ry),
        )
    }

    private fun bayesOptimalPath(
        k: AutoBowMotionKinematics,
        scene: SceneContext,
        ens: AutoBowModeEnsemble,
    ): AutoBowPredictedPath {
        val size = HORIZON_TICKS + 1
        val outX = DoubleArray(size)
        val outY = DoubleArray(size)
        val outZ = DoubleArray(size)
        val hitProbs = DoubleArray(size) { 1.0 }
        val basis = ens.basis
        val config = ens.hitConfig
        val applyLift = k.onGround &&
            scene.spd0 > 0.015 &&
            !k.isSneaking &&
            !k.isUsingItem &&
            !scene.bridgingMode &&
            !k.isInSlowMedium
        val effLift = if (applyLift) 0.16 * maxOf(0.25, 1.0 - 0.65 * scene.hopWeight) else 0.0

        for (step in 0 until size) {
            var meanX = 0.0
            var meanY = 0.0
            var meanZ = 0.0
            for (m in ens.weights.indices) {
                meanX += ens.weights[m] * ens.xs[m][step]
                meanY += ens.weights[m] * ens.ys[m][step]
                meanZ += ens.weights[m] * ens.zs[m][step]
            }
            if (basis == null || config == null) {
                outX[step] = meanX
                outY[step] = meanY
                outZ[step] = meanZ
            } else {
                val (opt, prob) = optimizeStep2D(
                    meanX = meanX,
                    meanY = meanY,
                    meanZ = meanZ,
                    ens = ens,
                    basis = basis,
                    config = config,
                    step = step,
                )
                outX[step] = opt.x
                outY[step] = opt.y
                outZ[step] = opt.z
                hitProbs[step] = prob
            }
            if (effLift > 0.0) {
                outY[step] += effLift * minOf(1.0, step / 8.0)
            }
        }
        val applyStaticLift = k.onGround &&
            scene.spd0 <= 0.05 &&
            !k.isSneaking &&
            !k.isUsingItem &&
            !scene.bridgingMode
        return AutoBowPredictedPath(
            xs = outX,
            ys = outY,
            zs = outZ,
            hitProbs = hitProbs,
            ensemble = ens,
            applyStaticLift = applyStaticLift,
            isSneaking = k.isSneaking,
        )
    }

    private fun optimizeStep2D(
        meanX: Double,
        meanY: Double,
        meanZ: Double,
        ens: AutoBowModeEnsemble,
        basis: AutoBowRayBasis,
        config: AutoBowHitProbConfig,
        step: Int,
    ): Pair<Vec3, Double> {
        val margin = ((step - 3) / 20.0).coerceIn(0.0, 0.30)
        val halfW = 0.30 + margin
        val halfH = 0.90 * basis.cosPitch + 0.30 * basis.sinPitch + margin
        val sigAlong = (0.14 + 0.055 * step * config.speedFactor) * config.regimeUncertainty
        val sigCross = (0.14 + 0.024 * step * config.speedFactor) * config.regimeUncertainty
        val sigH = hypot(sigAlong * basis.cosVelU, sigCross * basis.sinVelU) + 0.008 * step
        val sigV = (0.20 + 0.026 * step) * config.verticalUncertaintyScale + 0.008 * step

        val count = ens.weights.size
        val muU = DoubleArray(count)
        val muV = DoubleArray(count)
        for (m in 0 until count) {
            val dx = ens.xs[m][step] - meanX
            val dy = ens.ys[m][step] - meanY
            val dz = ens.zs[m][step] - meanZ
            muU[m] = dx * basis.ux + dz * basis.uz
            muV[m] = dx * basis.vx + dy * basis.vy + dz * basis.vz
        }

        var au = 0.0
        var av = 0.0
        repeat(2) {
            var sw = 0.0
            var su = 0.0
            var sv = 0.0
            for (m in 0 until count) {
                val w = ens.weights[m] * boxGaussianProb(au - muU[m], halfW, sigH) *
                    boxGaussianProb(av - muV[m], halfH, sigV)
                sw += w
                su += w * muU[m]
                sv += w * muV[m]
            }
            if (sw > 1.0E-9) {
                au = su / sw
                av = sv / sw
            }
        }
        var prob = 0.0
        for (m in 0 until count) {
            prob += ens.weights[m] * boxGaussianProb(au - muU[m], halfW, sigH) *
                boxGaussianProb(av - muV[m], halfH, sigV)
        }
        val opt = Vec3(
            meanX + au * basis.ux + av * basis.vx,
            meanY + av * basis.vy,
            meanZ + au * basis.uz + av * basis.vz,
        )
        return opt to prob
    }
}
