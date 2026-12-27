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
import net.minecraft.world.phys.Vec3
import kotlin.math.hypot
import kotlin.math.roundToInt

internal const val HORIZON_TICKS = 42
internal const val PLAYER_HALF_WIDTH = 0.295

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
    val ensemble: AutoBowModeEnsemble? = null,
    val applyStaticLift: Boolean = false,
    val isSneaking: Boolean = false,
    val stillTicks: Int = 0,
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

    fun modePositionAt(mode: Int, ticks: Double): Vec3 {
        val ens = ensemble ?: return Vec3(xs[0], ys[0], zs[0])
        val clamped = ticks.coerceIn(0.0, HORIZON_TICKS.toDouble())
        val lo = clamped.toInt().coerceAtMost(HORIZON_TICKS - 1)
        val frac = clamped - lo
        val mxs = ens.xs[mode]
        val mys = ens.ys[mode]
        val mzs = ens.zs[mode]
        return Vec3(
            mxs[lo] + (mxs[lo + 1] - mxs[lo]) * frac,
            mys[lo] + (mys[lo + 1] - mys[lo]) * frac,
            mzs[lo] + (mzs[lo + 1] - mzs[lo]) * frac,
        )
    }

    fun modeSigmasAt(ticks: Double): Pair<Double, Double> {
        val u = ticks.coerceIn(0.0, HORIZON_TICKS.toDouble())
        val ens = ensemble
        val basis = ens?.basis
        val config = ens?.hitConfig
        if (ens == null || basis == null || config == null) {
            val driftSlope = when {
                stillTicks >= 24 -> 0.013
                stillTicks >= 10 -> 0.017
                else -> 0.023
            }
            return (0.13 + driftSlope * u) to (0.18 + 0.018 * u)
        }
        val sigAlong = (0.14 + 0.055 * u * config.speedFactor) * config.regimeUncertainty
        val sigCross = (0.14 + 0.024 * u * config.speedFactor) * config.regimeUncertainty
        val sigH = hypot(sigAlong * basis.cosVelU, sigCross * basis.sinVelU) + 0.008 * u
        val sigV = (0.20 + 0.026 * u) * config.verticalUncertaintyScale + 0.008 * u
        return sigH to sigV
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
            return AutoBowMotionBayes.evaluateStaticHitProbability(
                aim = arrivalFeetPoint,
                pos = Vec3(xs[0], ys[0], zs[0]),
                ticks = ticks,
                stillTicks = stillTicks,
            )
        }
        val basis = ens.basis ?: return hitProbabilityAt(ticks)
        val config = ens.hitConfig ?: return hitProbabilityAt(ticks)
        val step = ticks.roundToInt().coerceIn(0, HORIZON_TICKS)
        return AutoBowMotionBayes.evaluateHitProbability(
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
