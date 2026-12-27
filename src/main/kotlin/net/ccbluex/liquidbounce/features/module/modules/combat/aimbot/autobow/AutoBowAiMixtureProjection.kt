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
import net.minecraft.core.Direction
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sqrt

private const val INV_SQRT_2PI = 0.3989422804014327
internal const val AI_FUSION_SIGMA_SCALE = 1.18
internal const val AI_GATE_SIGMA_SCALE = 1.25

internal class AutoBowAiPlaneFrame(
    val uH: Vec3,
    val uV: Vec3,
    val rHat: Vec3,
    val halfH: Double,
    val halfV: Double,
)

private class ProjectionBuffers(
    val cH: DoubleArray,
    val cV: DoubleArray,
    val cR: DoubleArray,
    val sigH: DoubleArray,
    val sigV: DoubleArray,
    val weights: DoubleArray,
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
        val aiModes = centers.size
        val codePath = ctx.codePath
        val codeCount = if (codePath != null && ctx.codeWeight > 1e-4) {
            codePath.ensemble?.weights?.size ?: 1
        } else {
            0
        }
        val total = aiModes + codeCount
        val frame = buildFrame(ctx.targetHeight, impactDir, flightTicks)
        val spreadVar = AutoBowAiBallistics.spreadVariance(ctx.shooter.trajectoryInfo, flightTicks)
        val aiExtraVar = spreadVar + 0.015 * ctx.age * ctx.age
        val buffers = ProjectionBuffers(
            cH = DoubleArray(total),
            cV = DoubleArray(total),
            cR = DoubleArray(total),
            sigH = DoubleArray(total),
            sigV = DoubleArray(total),
            weights = DoubleArray(total),
        )
        val sample = DoubleArray(7)
        val sigTime = (ctx.totalLead + flightTicks).coerceAtLeast(1.0)
        val hHalf = ctx.targetHeight * 0.5
        val aiScale = 1.0 - ctx.codeWeight

        for (m in 0 until aiModes) {
            val body = centers[m].add(0.0, hHalf, 0.0)
            buffers.cH[m] = body.dot(frame.uH)
            buffers.cV[m] = body.dot(frame.uV)
            buffers.cR[m] = body.dot(impactDir)
            ctx.mixture.sampleAt(m, sigTime, sample)
            val variances = projectedVariances(frame, sample, aiExtraVar, AI_FUSION_SIGMA_SCALE)
            buffers.sigH[m] = sqrt(variances.first).coerceAtLeast(0.05)
            buffers.sigV[m] = sqrt(variances.second).coerceAtLeast(0.05)
            buffers.weights[m] = aiScale * ctx.weights[m]
        }

        if (codePath != null && codeCount > 0) {
            fillCodeProjection(
                ctx = ctx,
                codePath = codePath,
                frame = frame,
                flightTicks = flightTicks,
                offset = aiModes,
                buffers = buffers,
            )
        }
        return AutoBowAiModeProjection(
            cH = buffers.cH,
            cV = buffers.cV,
            cR = buffers.cR,
            sigH = buffers.sigH,
            sigV = buffers.sigV,
            weights = buffers.weights,
            frame = frame,
        )
    }

    private fun fillCodeProjection(
        ctx: AutoBowAiSolverContext,
        codePath: AutoBowPredictedPath,
        frame: AutoBowAiPlaneFrame,
        flightTicks: Double,
        offset: Int,
        buffers: ProjectionBuffers,
    ) {
        val codeT = ctx.codeLead + flightTicks
        val (cSigH, cSigV) = codePath.modeSigmasAt(codeT)
        val hHalf = ctx.targetHeight * 0.5
        val ens = codePath.ensemble
        if (ens == null) {
            val staticLift = if (codePath.applyStaticLift) 0.08 else 0.0
            val body = codePath.positionAt(0.0).add(0.0, hHalf + staticLift, 0.0)
            buffers.cH[offset] = body.dot(frame.uH)
            buffers.cV[offset] = body.dot(frame.uV)
            buffers.cR[offset] = body.dot(frame.rHat)
            buffers.sigH[offset] = cSigH.coerceAtLeast(0.05)
            buffers.sigV[offset] = cSigV.coerceAtLeast(0.05)
            buffers.weights[offset] = ctx.codeWeight
            return
        }
        for (c in ens.weights.indices) {
            val idx = offset + c
            val body = codePath.modePositionAt(c, codeT).add(0.0, hHalf, 0.0)
            buffers.cH[idx] = body.dot(frame.uH)
            buffers.cV[idx] = body.dot(frame.uV)
            buffers.cR[idx] = body.dot(frame.rHat)
            buffers.sigH[idx] = cSigH.coerceAtLeast(0.05)
            buffers.sigV[idx] = cSigV.coerceAtLeast(0.05)
            buffers.weights[idx] = ctx.codeWeight * ens.weights[c]
        }
    }

    fun expectedHitProbability(
        ctx: AutoBowAiSolverContext,
        aimPoint: Vec3,
        impactDir: Vec3,
        flightTicks: Double,
        aiSigmaScale: Double = AI_FUSION_SIGMA_SCALE,
    ): Double {
        val frame = buildFrame(ctx.targetHeight, impactDir, flightTicks)
        val spreadVar = AutoBowAiBallistics.spreadVariance(ctx.shooter.trajectoryInfo, flightTicks)
        val aiProb = expectedAiProbability(ctx, aimPoint, frame, flightTicks, spreadVar, aiSigmaScale)
        val codePath = ctx.codePath
        if (codePath == null || ctx.codeWeight <= 1e-4) {
            return aiProb
        }
        val codeProb = expectedCodeProbability(ctx, codePath, aimPoint, frame, flightTicks)
        return (1.0 - ctx.codeWeight) * aiProb + ctx.codeWeight * codeProb
    }

    fun calibratedGateProbability(
        ctx: AutoBowAiSolverContext,
        aimPoint: Vec3,
        impactDir: Vec3,
        flightTicks: Double,
        dist: Double,
    ): Double {
        val frame = buildFrame(ctx.targetHeight, impactDir, flightTicks)
        val spreadVar = AutoBowAiBallistics.spreadVariance(ctx.shooter.trajectoryInfo, flightTicks)
        val aiProb = expectedAiProbability(ctx, aimPoint, frame, flightTicks, spreadVar, AI_GATE_SIGMA_SCALE)
        val codePath = ctx.codePath
        if (codePath == null || ctx.codeWeight <= 1e-4) {
            return aiProb
        }
        val codeProb = expectedCodeProbability(ctx, codePath, aimPoint, frame, flightTicks)
        val fused = (1.0 - ctx.codeWeight) * aiProb + ctx.codeWeight * codeProb
        return if (dist >= 35.0) minOf(fused, 0.55 * aiProb + 0.45 * codeProb) else fused
    }

    private fun expectedAiProbability(
        ctx: AutoBowAiSolverContext,
        aimPoint: Vec3,
        frame: AutoBowAiPlaneFrame,
        flightTicks: Double,
        spreadVar: Double,
        aiSigmaScale: Double,
    ): Double {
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
            val variances = projectedVariances(frame, sample, spreadVar, aiSigmaScale)
            val dh = dx * frame.uH.x + dy * frame.uH.y + dz * frame.uH.z
            val dv = dx * frame.uV.x + dy * frame.uV.y + dz * frame.uV.z
            totalP += weight * boxGaussianProb(dh, frame.halfH, sqrt(variances.first).coerceAtLeast(0.05)) *
                boxGaussianProb(dv, frame.halfV, sqrt(variances.second).coerceAtLeast(0.05))
        }
        return totalP
    }

    private fun expectedCodeProbability(
        ctx: AutoBowAiSolverContext,
        codePath: AutoBowPredictedPath,
        aimPoint: Vec3,
        frame: AutoBowAiPlaneFrame,
        flightTicks: Double,
    ): Double {
        val codeT = ctx.codeLead + flightTicks
        val (cSigH, cSigV) = codePath.modeSigmasAt(codeT)
        val sh = cSigH.coerceAtLeast(0.05)
        val sv = cSigV.coerceAtLeast(0.05)
        val hHalf = ctx.targetHeight * 0.5
        val ens = codePath.ensemble
        if (ens == null) {
            val staticLift = if (codePath.applyStaticLift) 0.08 else 0.0
            val p = codePath.positionAt(0.0)
            val dx = aimPoint.x - p.x
            val dy = aimPoint.y - (p.y + hHalf + staticLift)
            val dz = aimPoint.z - p.z
            val dh = dx * frame.uH.x + dy * frame.uH.y + dz * frame.uH.z
            val dv = dx * frame.uV.x + dy * frame.uV.y + dz * frame.uV.z
            return boxGaussianProb(dh, frame.halfH, sh) * boxGaussianProb(dv, frame.halfV, sv)
        }
        var totalP = 0.0
        for (c in ens.weights.indices) {
            val w = ens.weights[c]
            if (w < 1e-4) {
                continue
            }
            val p = codePath.modePositionAt(c, codeT)
            val dx = aimPoint.x - p.x
            val dy = aimPoint.y - (p.y + hHalf)
            val dz = aimPoint.z - p.z
            val dh = dx * frame.uH.x + dy * frame.uH.y + dz * frame.uH.z
            val dv = dx * frame.uV.x + dy * frame.uV.y + dz * frame.uV.z
            totalP += w * boxGaussianProb(dh, frame.halfH, sh) * boxGaussianProb(dv, frame.halfV, sv)
        }
        return totalP
    }

    fun visibleModeWeight(
        ctx: AutoBowAiSolverContext,
        centers: Array<Vec3>,
        flightTicks: Double,
    ): Double {
        val level = ctx.shooter.level
        val shooter = ctx.shooter.shooter
        val eye = ctx.shooter.eyePos
        var aiVis = 0.0
        for (m in centers.indices) {
            val w = ctx.weights[m]
            if (w < 0.05) {
                continue
            }
            val pt = centers[m].add(0.0, 1.15, 0.0)
            if (AutoBowArrowClearance.isSightClear(level, shooter, eye, pt)) {
                aiVis += w
            }
        }
        val codePath = ctx.codePath ?: return aiVis
        if (ctx.codeWeight <= 1e-4) {
            return aiVis
        }
        val codeVis = codePath.visibleModeWeight(ctx.codeLead + flightTicks) { pt ->
            AutoBowArrowClearance.isSightClear(level, shooter, eye, pt)
        }
        return (1.0 - ctx.codeWeight) * aiVis + ctx.codeWeight * codeVis
    }

    fun projectedVariances(
        frame: AutoBowAiPlaneFrame,
        sample: DoubleArray,
        spreadVar: Double,
        sigmaScale: Double = 1.0,
    ): Pair<Double, Double> {
        val sx = sample[3].coerceAtLeast(0.05) * sigmaScale
        val sy = sample[4].coerceAtLeast(0.05) * sigmaScale
        val sz = sample[5].coerceAtLeast(0.05) * sigmaScale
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
    val obsWeights: DoubleArray,
    val weights: DoubleArray,
    val yAdjust: DoubleArray,
    var codeWeight: Double = 0.0,
) {
    val shooter: AutoBowAiShooterState get() = req.shooterState
    val mixture: MotionMixture get() = req.targetMixture.mixture
    val targetHeight: Double get() = req.targetMixture.targetHeight
    val age: Double get() = req.targetMixture.age
    val totalLead: Double get() = req.targetMixture.totalLead
    val codeSnapshot: AutoBowCodeSnapshot? get() = req.codeSnapshot
    val codePath: AutoBowPredictedPath? get() = req.codeSnapshot?.path
    val codeLead: Double get() = req.codeLead
    val codeSkill: Double get() = req.codeSkill

    fun reweightByObservedMotion(obsDelta: Vec3) {
        val sample = DoubleArray(7)
        var wSum = 0.0
        for (mode in obsWeights.indices) {
            mixture.sampleAt(mode, age, sample)
            val dx = obsDelta.x - sample[0]
            val dy = obsDelta.y - sample[1]
            val dz = obsDelta.z - sample[2]
            val vx = sample[3] * sample[3] + 0.09
            val vy = sample[4] * sample[4] + 0.09
            val vz = sample[5] * sample[5] + 0.09
            val logLike = (-0.5 * (dx * dx / vx + dy * dy / vy + dz * dz / vz)).coerceAtLeast(-3.0)
            obsWeights[mode] *= exp(logLike)
            wSum += obsWeights[mode]
        }
        if (wSum > 1e-9) {
            for (i in obsWeights.indices) {
                obsWeights[i] /= wSum
                weights[i] = obsWeights[i]
            }
        }
    }

    fun updateCodeWeight(flightTicks: Double) {
        val snap = codeSnapshot
        if (snap == null) {
            codeWeight = 0.0
            return
        }
        val base = baseCodePrior(snap, flightTicks)
        val priorOdds = base / (1.0 - base)
        val dampedSkill = (0.5 + 0.65 * (codeSkill - 0.5)).coerceIn(0.18, 0.82)
        val skillOdds = dampedSkill / (1.0 - dampedSkill)
        codeWeight = (priorOdds * skillOdds / (1.0 + priorOdds * skillOdds)).coerceIn(0.08, 0.90)
    }

    private fun baseCodePrior(snap: AutoBowCodeSnapshot, flightTicks: Double): Double {
        val path = snap.path
        val k = snap.kinematics
        var base = when {
            flightTicks <= 4.5 -> 0.58
            flightTicks <= 10.0 -> 0.58 - 0.30 * (flightTicks - 4.5) / 5.5
            flightTicks <= 16.0 -> 0.28 - 0.08 * (flightTicks - 10.0) / 6.0
            else -> 0.20 - 0.04 * ((flightTicks - 16.0) / 8.0).coerceIn(0.0, 1.0)
        }
        if (path.isStatic) {
            base = maxOf(base, if (path.stillTicks >= 10) 0.76 else 0.58)
        }
        if (k.isInSlowMedium) {
            base = maxOf(base, 0.78)
        }
        if (flightTicks <= 7.0 && k.context.nearestOtherDist < 4.5) {
            base = maxOf(base, 0.64)
        }
        if (flightTicks <= 7.0 && k.stats.reversalCount >= 2) {
            base = maxOf(base, 0.65)
        }
        if (age >= 2.0) {
            base = minOf(0.88, base + 0.12 * (age - 1.0))
        }
        return base
    }

    fun conditionModesOnWorld(centers: Array<Vec3>, flightTicks: Double) {
        val h = targetHeight
        val level = shooter.level
        val entity = shooter.shooter
        val checkMid = flightTicks >= 6.0
        val midTime = age + totalLead + flightTicks * 0.5
        var wSum = 0.0
        for (mode in centers.indices) {
            val pt = centers[mode]
            val box = AABB(pt.x - 0.26, pt.y + 0.05, pt.z - 0.26, pt.x + 0.26, pt.y + h - 0.05, pt.z + 0.26)
            if (!level.noBlockCollision(entity, box)) {
                adjustCollidingMode(centers, mode, pt, box)
            } else if (checkMid) {
                val mid = anchors[mode] + mixture.offsetAt(mode, midTime)
                val midBox = AABB(
                    mid.x - 0.26,
                    mid.y + 0.65,
                    mid.z - 0.26,
                    mid.x + 0.26,
                    mid.y + h - 0.05,
                    mid.z + 0.26,
                )
                if (!level.noBlockCollision(entity, midBox)) {
                    weights[mode] *= 0.40
                }
            }
            wSum += weights[mode]
        }
        if (wSum > 1e-9) {
            for (i in weights.indices) {
                weights[i] /= wSum
            }
        }
    }

    private fun adjustCollidingMode(centers: Array<Vec3>, mode: Int, pt: Vec3, box: AABB) {
        val level = shooter.level
        val entity = shooter.shooter
        val feetBox = AABB(pt.x - 0.16, pt.y + 0.02, pt.z - 0.16, pt.x + 0.16, pt.y + 0.64, pt.z + 0.16)
        val top = level.getBlockCollisions(entity, feetBox)
            .maxOfOrNull { it.max(Direction.Axis.Y) }
        if (top != null && top - pt.y in 0.0..0.62 && level.noBlockCollision(entity, box.move(0.0, top - pt.y, 0.0))) {
            yAdjust[mode] = top - pt.y
            centers[mode] = Vec3(pt.x, top, pt.z)
        } else if (!level.noBlockCollision(entity, box.move(0.0, 0.55, 0.0))) {
            weights[mode] *= 0.25
        }
    }
}
