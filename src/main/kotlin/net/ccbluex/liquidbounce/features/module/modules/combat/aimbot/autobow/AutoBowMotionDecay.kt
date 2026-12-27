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

import net.minecraft.world.phys.Vec3
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.pow

internal class AutoBowDecayModel(
    val decayTick: Double,
    val rFast: Double,
    val rSlow: Double,
    val wSlowEff: Double,
    val macroVx: Double,
    val macroVz: Double,
)

internal class AutoBowDecayInput(
    val k: AutoBowMotionKinematics,
    val vel0: Vec3,
    val align: Double,
    val speedBridge: Boolean,
    val bridgingMode: Boolean,
    val inMelee: Boolean,
    val bowDuelStrafe: Boolean,
)

internal object AutoBowMotionDecay {

    fun buildDecayModel(input: AutoBowDecayInput): AutoBowDecayModel {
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
        return AutoBowDecayModel(
            decayTick = decayTick,
            rFast = rFast,
            rSlow = rSlow,
            wSlowEff = wSlowEff,
            macroVx = vmx,
            macroVz = vmz,
        )
    }

    fun computeAccelTarget(k: AutoBowMotionKinematics, align: Double, spd0: Double): Double {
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

    fun computeHopWeight(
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

    private fun computePersistenceAndDecay(input: AutoBowDecayInput): Pair<Double, Double> {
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

    private fun baseTau(input: AutoBowDecayInput): Double {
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

    private fun isStraightRun(input: AutoBowDecayInput, inMelee: Boolean): Boolean {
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
}
