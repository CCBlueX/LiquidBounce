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

import net.ccbluex.liquidbounce.deeplearn.motion.MotionMixture
import net.ccbluex.liquidbounce.utils.math.boxGaussianProb
import net.ccbluex.liquidbounce.utils.math.plus
import net.ccbluex.liquidbounce.utils.math.times
import net.minecraft.world.phys.Vec3
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sqrt

private const val INV_SQRT_2PI = 0.3989422804014327

internal class AutoBowAiPlaneFrame(
    val uH: Vec3,
    val uV: Vec3,
    val rHat: Vec3,
    val halfH: Double,
    val halfV: Double,
)

internal class AutoBowAiModeProjection(
    private val cH: DoubleArray,
    private val cV: DoubleArray,
    private val cR: DoubleArray,
    private val sigH: DoubleArray,
    private val sigV: DoubleArray,
    private val weights: DoubleArray,
    private val frame: AutoBowAiPlaneFrame,
) {

    fun optimize(starts: List<Vec3>): Vec3 {
        var bestH = starts[0].dot(frame.uH)
        var bestV = starts[0].dot(frame.uV)
        var bestP = probabilityAt(bestH, bestV)

        for (start in starts) {
            val refined = refine(start.dot(frame.uH), start.dot(frame.uV))
            if (refined.third > bestP) {
                bestH = refined.first
                bestV = refined.second
                bestP = refined.third
            }
        }
        val optR = weightedDepthAt(bestH, bestV)
        return frame.uH * bestH + frame.uV * bestV + frame.rHat * optR
    }

    private fun refine(initH: Double, initV: Double): Triple<Double, Double, Double> {
        var curH = initH
        var curV = initV
        var bestH = curH
        var bestV = curV
        var bestP = probabilityAt(curH, curV)
        val stepBuf = DoubleArray(4)

        repeat(6) {
            accumulateGradients(curH, curV, stepBuf)
            val stepH = (stepBuf[0] / maxOf(stepBuf[2], 0.25)).coerceIn(-0.45, 0.45)
            val stepV = (stepBuf[1] / maxOf(stepBuf[3], 0.25)).coerceIn(-0.45, 0.45)
            val candH = curH + 0.75 * stepH
            val candV = curV + 0.75 * stepV
            val candP = probabilityAt(candH, candV)
            if (candP > bestP) {
                bestH = candH
                bestV = candV
                bestP = candP
                curH = candH
                curV = candV
            } else {
                curH = 0.5 * (curH + candH)
                curV = 0.5 * (curV + candV)
            }
        }
        return Triple(bestH, bestV, bestP)
    }

    private fun accumulateGradients(curH: Double, curV: Double, out: DoubleArray) {
        out.fill(0.0)
        val halfH = frame.halfH
        val halfV = frame.halfV
        for (m in weights.indices) {
            val w = weights[m]
            if (w < 1e-4) {
                continue
            }
            val sh = sigH[m]
            val sv = sigV[m]
            val dh = curH - cH[m]
            val dv = curV - cV[m]
            val ph = boxGaussianProb(dh, halfH, sh)
            val pv = boxGaussianProb(dv, halfV, sv)
            val zHp = (dh + halfH) / sh
            val zHm = (dh - halfH) / sh
            val zVp = (dv + halfV) / sv
            val zVm = (dv - halfV) / sv
            val pdfHp = INV_SQRT_2PI * exp(-0.5 * zHp * zHp) / sh
            val pdfHm = INV_SQRT_2PI * exp(-0.5 * zHm * zHm) / sh
            val pdfVp = INV_SQRT_2PI * exp(-0.5 * zVp * zVp) / sv
            val pdfVm = INV_SQRT_2PI * exp(-0.5 * zVm * zVm) / sv
            out[0] += w * pv * (pdfHp - pdfHm)
            out[1] += w * ph * (pdfVp - pdfVm)
            out[2] += w * pv * (zHp * pdfHp - zHm * pdfHm) / sh
            out[3] += w * ph * (zVp * pdfVp - zVm * pdfVm) / sv
        }
    }

    private fun probabilityAt(aH: Double, aV: Double): Double {
        var total = 0.0
        for (m in weights.indices) {
            val w = weights[m]
            if (w >= 1e-4) {
                total += w * boxGaussianProb(aH - cH[m], frame.halfH, sigH[m]) *
                    boxGaussianProb(aV - cV[m], frame.halfV, sigV[m])
            }
        }
        return total
    }

    private fun weightedDepthAt(aH: Double, aV: Double): Double {
        var num = 0.0
        var den = 0.0
        for (m in weights.indices) {
            val w = weights[m]
            if (w >= 1e-4) {
                val p = w * boxGaussianProb(aH - cH[m], frame.halfH, sigH[m]) *
                    boxGaussianProb(aV - cV[m], frame.halfV, sigV[m])
                num += p * cR[m]
                den += p
            }
        }
        if (den > 1e-9) {
            return num / den
        }
        var fallback = 0.0
        for (m in weights.indices) {
            fallback += weights[m] * cR[m]
        }
        return fallback
    }
}

internal object AutoBowAiMixtureProjection {

    fun buildFrame(targetHeight: Double, impactDir: Vec3, flightTicks: Double): AutoBowAiPlaneFrame {
        val uH = AutoBowAiBallistics.horizontalRight(impactDir)
        val margin = ((flightTicks - 2.0) / 20.0).coerceIn(0.0, 0.3)
        val halfH = 0.30 + 0.85 * margin
        val horizCos = sqrt((1.0 - impactDir.y * impactDir.y).coerceAtLeast(0.0))
        val halfV = (targetHeight * 0.48 + 0.55 * margin) * horizCos + halfH * abs(impactDir.y)
        return AutoBowAiPlaneFrame(
            uH = uH,
            uV = impactDir.cross(uH),
            rHat = impactDir,
            halfH = halfH,
            halfV = halfV,
        )
    }

    fun create(
        ctx: AutoBowAiSolverContext,
        centers: Array<Vec3>,
        impactDir: Vec3,
        flightTicks: Double,
    ): AutoBowAiModeProjection {
        val modes = centers.size
        val frame = buildFrame(ctx.targetHeight, impactDir, flightTicks)
        val spreadVar = AutoBowAiBallistics.spreadVariance(ctx.shooter.trajectoryInfo, flightTicks)
        val cH = DoubleArray(modes)
        val cV = DoubleArray(modes)
        val cR = DoubleArray(modes)
        val sigH = DoubleArray(modes)
        val sigV = DoubleArray(modes)
        val sample = DoubleArray(7)
        val sigTime = (ctx.totalLead + flightTicks).coerceAtLeast(1.0)
        val hHalf = ctx.targetHeight * 0.5

        for (m in 0 until modes) {
            val body = centers[m].add(0.0, hHalf, 0.0)
            cH[m] = body.dot(frame.uH)
            cV[m] = body.dot(frame.uV)
            cR[m] = body.dot(impactDir)

            ctx.mixture.sampleAt(m, sigTime, sample)
            val variances = projectedVariances(frame, sample, spreadVar)
            sigH[m] = sqrt(variances.first).coerceAtLeast(0.05)
            sigV[m] = sqrt(variances.second).coerceAtLeast(0.05)
        }
        return AutoBowAiModeProjection(
            cH = cH,
            cV = cV,
            cR = cR,
            sigH = sigH,
            sigV = sigV,
            weights = ctx.weights,
            frame = frame,
        )
    }

    fun expectedHitProbability(
        ctx: AutoBowAiSolverContext,
        aimPoint: Vec3,
        impactDir: Vec3,
        flightTicks: Double,
    ): Double {
        val frame = buildFrame(ctx.targetHeight, impactDir, flightTicks)
        val spreadVar = AutoBowAiBallistics.spreadVariance(ctx.shooter.trajectoryInfo, flightTicks)
        val posTime = ctx.age + ctx.totalLead + flightTicks
        val sigTime = (ctx.totalLead + flightTicks).coerceAtLeast(1.0)
        val sample = DoubleArray(7)
        var totalP = 0.0
        for (mode in 0 until ctx.mixture.modes) {
            val weight = ctx.weights[mode]
            if (weight < 1e-4) {
                continue
            }
            ctx.mixture.sampleAt(mode, posTime, sample)
            val dx = aimPoint.x - (ctx.anchors[mode].x + sample[0])
            val dy = aimPoint.y - (ctx.anchors[mode].y + sample[1] + ctx.yAdjust[mode] + ctx.targetHeight * 0.5)
            val dz = aimPoint.z - (ctx.anchors[mode].z + sample[2])
            ctx.mixture.sampleAt(mode, sigTime, sample)
            val variances = projectedVariances(frame, sample, spreadVar)
            val dh = dx * frame.uH.x + dy * frame.uH.y + dz * frame.uH.z
            val dv = dx * frame.uV.x + dy * frame.uV.y + dz * frame.uV.z
            totalP += weight * boxGaussianProb(dh, frame.halfH, sqrt(variances.first).coerceAtLeast(0.05)) *
                boxGaussianProb(dv, frame.halfV, sqrt(variances.second).coerceAtLeast(0.05))
        }
        return totalP
    }

    fun projectedVariances(frame: AutoBowAiPlaneFrame, sample: DoubleArray, spreadVar: Double): Pair<Double, Double> {
        val sx = sample[3].coerceAtLeast(0.05)
        val sy = sample[4].coerceAtLeast(0.05)
        val sz = sample[5].coerceAtLeast(0.05)
        val covXz = sample[6].coerceIn(-0.98, 0.98) * sx * sz
        val uH = frame.uH
        val uV = frame.uV
        val varH = uH.x * uH.x * sx * sx + uH.z * uH.z * sz * sz + 2.0 * uH.x * uH.z * covXz + spreadVar
        val varV = uV.x * uV.x * sx * sx + uV.y * uV.y * sy * sy + uV.z * uV.z * sz * sz +
            2.0 * uV.x * uV.z * covXz + spreadVar
        return varH to varV
    }

    fun weightedMean(points: Array<Vec3>, weights: DoubleArray): Vec3 {
        var x = 0.0
        var y = 0.0
        var z = 0.0
        var wSum = 0.0
        for (i in points.indices) {
            val w = weights[i]
            x += points[i].x * w
            y += points[i].y * w
            z += points[i].z * w
            wSum += w
        }
        return if (wSum > 1e-9) Vec3(x / wSum, y / wSum, z / wSum) else points[0]
    }

    fun weightedGeometricMedian(points: Array<Vec3>, weights: DoubleArray, init: Vec3): Vec3 {
        var cur = init
        repeat(6) {
            var nx = 0.0
            var ny = 0.0
            var nz = 0.0
            var denom = 0.0
            for (i in points.indices) {
                val dx = points[i].x - cur.x
                val dy = (points[i].y - cur.y) * 0.5
                val dz = points[i].z - cur.z
                val inv = weights[i] / sqrt(dx * dx + dy * dy + dz * dz + 0.36)
                nx += points[i].x * inv
                ny += points[i].y * inv
                nz += points[i].z * inv
                denom += inv
            }
            if (denom > 1e-9) {
                cur = Vec3(nx / denom, ny / denom, nz / denom)
            }
        }
        return cur
    }
}

internal class AutoBowAiSolverContext(
    val req: AutoBowAiAimRequest,
    val anchors: Array<Vec3>,
    val weights: DoubleArray,
    val yAdjust: DoubleArray,
) {
    val shooter: AutoBowAiShooterState get() = req.shooterState
    val mixture: MotionMixture get() = req.targetMixture.mixture
    val targetHeight: Double get() = req.targetMixture.targetHeight
    val age: Double get() = req.targetMixture.age
    val totalLead: Double get() = req.targetMixture.totalLead
}
