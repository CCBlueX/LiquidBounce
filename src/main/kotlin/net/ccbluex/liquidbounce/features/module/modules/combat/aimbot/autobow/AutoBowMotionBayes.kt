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

import net.ccbluex.liquidbounce.utils.math.boxGaussianProb
import net.ccbluex.liquidbounce.utils.render.trajectory.TrajectoryInfo
import net.minecraft.world.phys.Vec3
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sqrt

internal object AutoBowMotionBayes {

    fun buildImpactRayBasis(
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

    fun buildHitProbConfig(k: AutoBowMotionKinematics, scene: AutoBowSceneContext): AutoBowHitProbConfig {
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

    fun bayesOptimalPath(
        k: AutoBowMotionKinematics,
        scene: AutoBowSceneContext,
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
            val mean = weightedModeMean(ens, step)
            val point = if (basis == null || config == null) {
                mean
            } else {
                val (opt, prob) = optimizeStep2D(mean = mean, ens = ens, basis = basis, config = config, step = step)
                hitProbs[step] = prob
                opt
            }
            outX[step] = point.x
            outY[step] = point.y + if (effLift > 0.0) effLift * minOf(1.0, step / 8.0) else 0.0
            outZ[step] = point.z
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

    fun evaluateHitProbability(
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

    fun evaluateStaticHitProbability(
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

    fun requiredHitProbability(dist: Double, overheld: Int): Double {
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

    private fun weightedModeMean(ens: AutoBowModeEnsemble, step: Int): Vec3 {
        var meanX = 0.0
        var meanY = 0.0
        var meanZ = 0.0
        for (m in ens.weights.indices) {
            meanX += ens.weights[m] * ens.xs[m][step]
            meanY += ens.weights[m] * ens.ys[m][step]
            meanZ += ens.weights[m] * ens.zs[m][step]
        }
        return Vec3(meanX, meanY, meanZ)
    }

    private fun optimizeStep2D(
        mean: Vec3,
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
            val dx = ens.xs[m][step] - mean.x
            val dy = ens.ys[m][step] - mean.y
            val dz = ens.zs[m][step] - mean.z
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
            mean.x + au * basis.ux + av * basis.vx,
            mean.y + av * basis.vy,
            mean.z + au * basis.uz + av * basis.vz,
        )
        return opt to prob
    }
}
