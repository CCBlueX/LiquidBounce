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
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.math.fma
import net.ccbluex.liquidbounce.utils.math.minus
import net.ccbluex.liquidbounce.utils.math.plus
import net.minecraft.world.phys.Vec3
import kotlin.math.abs

internal data class AutoBowAiAimSolution(
    val rotation: Rotation,
    val hitProbability: Double,
    val clearFactor: Double,
    val distance: Double,
    val aimPoint: Vec3,
    val flightTicks: Double,
    val visibleWeight: Double,
    val context: AutoBowAiSolverContext,
)

internal class AutoBowAiTargetMixture(
    val enemyPos: Vec3,
    val originPos: Vec3?,
    val targetHeight: Double,
    val mixture: MotionMixture,
    val age: Double,
    val totalLead: Double,
)

internal class AutoBowAiAimRequest(
    val shooterState: AutoBowAiShooterState,
    val targetMixture: AutoBowAiTargetMixture,
    val clearMode: AutoBowClearMode,
    val codeSnapshot: AutoBowCodeSnapshot? = null,
    val codeLead: Double = 0.0,
    val codeSkill: Double = 0.5,
)

internal object AutoBowAiAimSolver {

    fun solve(req: AutoBowAiAimRequest): AutoBowAiAimSolution? {
        val tm = req.targetMixture
        val mix = tm.mixture
        val anchors = Array(mix.modes) { mode -> tm.enemyPos - mix.offsetAt(mode, tm.age) }
        val obsWeights = DoubleArray(mix.modes) { mode -> mix.weight(mode) }
        val ctx = AutoBowAiSolverContext(
            req = req,
            anchors = anchors,
            obsWeights = obsWeights,
            weights = obsWeights.copyOf(),
            yAdjust = DoubleArray(mix.modes),
        )
        val origin = tm.originPos
        if (origin != null && tm.age >= 0.5) {
            val obsDelta = tm.enemyPos - origin
            val snap = req.codeSnapshot
            val observedValid = obsDelta.lengthSqr() > 1.0E-6 ||
                (snap != null && snap.isFreshPacket && snap.kinematics.stats.stale >= 3)
            if (observedValid) {
                ctx.reweightByObservedMotion(obsDelta)
            }
        }
        return evaluateCandidates(ctx)
    }

    private fun evaluateCandidates(ctx: AutoBowAiSolverContext): AutoBowAiAimSolution? {
        var evalFlight = solveMeanFlightTime(ctx) ?: return null
        ctx.updateCodeWeight(evalFlight)
        var centers = buildConditionedCenters(ctx, evalFlight)

        var pMean = AutoBowAiMixtureProjection.weightedMean(centers, ctx.weights)
        var pGeo = AutoBowAiMixtureProjection.weightedGeometricMedian(centers, ctx.weights, pMean)
        val geoBody = pGeo.add(0.0, ctx.targetHeight * 0.5, 0.0)
        var impactDir = ctx.shooter.solveLaunch(geoBody)?.let {
            ctx.shooter.impactDirection(it.first, it.second)
        } ?: (geoBody - ctx.shooter.sourcePos).normalize()
        var pBayes = optimizeBodyPoint(
            ctx = ctx,
            centers = centers,
            impactDir = impactDir,
            flightTicks = evalFlight,
            pGeo = pGeo,
            pMean = pMean,
        )

        val refinedLaunch = ctx.shooter.solveLaunch(pBayes)
        if (refinedLaunch != null && abs(refinedLaunch.second - evalFlight) > 0.25) {
            evalFlight = refinedLaunch.second
            ctx.updateCodeWeight(evalFlight)
            centers = buildConditionedCenters(ctx, evalFlight)
            pMean = AutoBowAiMixtureProjection.weightedMean(centers, ctx.weights)
            pGeo = AutoBowAiMixtureProjection.weightedGeometricMedian(centers, ctx.weights, pMean)
            impactDir = ctx.shooter.impactDirection(refinedLaunch.first, evalFlight)
            pBayes = optimizeBodyPoint(
                ctx = ctx,
                centers = centers,
                impactDir = impactDir,
                flightTicks = evalFlight,
                pGeo = pGeo,
                pMean = pMean,
            )
        }

        val visibleWeight = AutoBowAiMixtureProjection.visibleModeWeight(ctx, centers, evalFlight)
        val candidates = buildCoverCandidates(
            ctx = ctx,
            centers = centers,
            pBayes = pBayes,
            pGeo = pGeo,
            pMean = pMean,
            evalFlight = evalFlight,
            uH = AutoBowAiBallistics.horizontalRight(impactDir),
        )
        return selectBestCandidate(ctx, candidates, visibleWeight)
    }

    private fun buildConditionedCenters(ctx: AutoBowAiSolverContext, flightTicks: Double): Array<Vec3> {
        for (mode in ctx.weights.indices) {
            ctx.weights[mode] = ctx.obsWeights[mode]
            ctx.yAdjust[mode] = 0.0
        }
        val centers = Array(ctx.mixture.modes) { mode ->
            ctx.anchors[mode] + ctx.mixture.offsetAt(mode, ctx.age + ctx.totalLead + flightTicks)
        }
        ctx.conditionModesOnWorld(centers, flightTicks)
        return centers
    }

    private fun optimizeBodyPoint(
        ctx: AutoBowAiSolverContext,
        centers: Array<Vec3>,
        impactDir: Vec3,
        flightTicks: Double,
        pGeo: Vec3,
        pMean: Vec3,
    ): Vec3 {
        val proj = AutoBowAiMixtureProjection.create(ctx, centers, impactDir, flightTicks)
        val hHalf = ctx.targetHeight * 0.5
        val starts = ArrayList<Vec3>(7)
        starts.add(pGeo.add(0.0, hHalf, 0.0))
        starts.add(pMean.add(0.0, hHalf, 0.0))
        ctx.codePath?.let { codePath ->
            val lift = if (codePath.isStatic && codePath.applyStaticLift) 0.08 else 0.0
            starts.add(codePath.positionAt(ctx.codeLead + flightTicks).add(0.0, hHalf + lift, 0.0))
        }
        val order = ctx.weights.indices.sortedByDescending { ctx.weights[it] }
        for (i in 0 until minOf(4, order.size)) {
            starts.add(centers[order[i]].add(0.0, hHalf, 0.0))
        }
        return proj.optimize(starts)
    }

    private fun selectBestCandidate(
        ctx: AutoBowAiSolverContext,
        candidates: List<Vec3>,
        visibleWeight: Double,
    ): AutoBowAiAimSolution? {
        var bestFull: AutoBowAiAimSolution? = null
        var bestFullProb = -1.0
        var bestRaw: AutoBowAiAimSolution? = null
        var bestRawScore = -1.0
        var bestAny: AutoBowAiAimSolution? = null
        var bestAnyProb = -1.0

        for (targetPt in candidates) {
            val evaluated = scoreCandidate(ctx, targetPt, visibleWeight) ?: continue
            if (evaluated.clearFactor >= CLEAR_FULL) {
                if (evaluated.hitProbability > bestFullProb) {
                    bestFullProb = evaluated.hitProbability
                    bestFull = evaluated
                }
            } else if (evaluated.clearFactor > 0.0) {
                val score = evaluated.clearFactor * evaluated.hitProbability
                if (score > bestRawScore) {
                    bestRawScore = score
                    bestRaw = evaluated
                }
            }
            if (evaluated.hitProbability > bestAnyProb) {
                bestAnyProb = evaluated.hitProbability
                bestAny = evaluated
            }
        }
        return bestFull ?: when (ctx.req.clearMode) {
            AutoBowClearMode.FULL_CLEAR -> null
            AutoBowClearMode.RAW_CLEAR -> bestRaw
            AutoBowClearMode.ANY -> bestRaw ?: bestAny
        }
    }

    private fun buildCoverCandidates(
        ctx: AutoBowAiSolverContext,
        centers: Array<Vec3>,
        pBayes: Vec3,
        pGeo: Vec3,
        pMean: Vec3,
        evalFlight: Double,
        uH: Vec3,
    ): List<Vec3> {
        val h = ctx.targetHeight
        val out = ArrayList<Vec3>(20)
        out.add(pBayes)
        out.add(pBayes.add(0.0, h * 0.10, 0.0))
        out.add(pBayes.add(0.0, h * 0.20, 0.0))
        out.add(pBayes.add(0.0, h * 0.34, 0.0))
        out.add(pBayes.add(0.0, -h * 0.10, 0.0))
        out.add(pBayes.add(0.0, h * 0.04, 0.0).fma(0.20, uH))
        out.add(pBayes.add(0.0, h * 0.04, 0.0).fma(-0.20, uH))
        out.add(pBayes.add(0.0, h * 0.20, 0.0).fma(0.22, uH))
        out.add(pBayes.add(0.0, h * 0.20, 0.0).fma(-0.22, uH))

        ctx.codePath?.let { codePath ->
            val lift = if (codePath.isStatic && codePath.applyStaticLift) 0.08 else 0.0
            val codeBody = codePath.positionAt(ctx.codeLead + evalFlight).add(0.0, h * 0.50 + lift, 0.0)
            if (codeBody.distanceToSqr(pBayes) > 0.02) {
                out.add(codeBody)
                out.add(codeBody.add(0.0, h * 0.16, 0.0))
            }
        }
        val geoBody = pGeo.add(0.0, h * 0.50, 0.0)
        if (geoBody.distanceToSqr(pBayes) > 0.04) {
            out.add(geoBody)
        }
        val meanBody = pMean.add(0.0, h * 0.50, 0.0)
        if (meanBody.distanceToSqr(pBayes) > 0.05 && meanBody.distanceToSqr(geoBody) > 0.05) {
            out.add(meanBody)
        }
        addTopModeCandidates(ctx, centers, pBayes, out)
        return out
    }

    private fun addTopModeCandidates(
        ctx: AutoBowAiSolverContext,
        centers: Array<Vec3>,
        pBayes: Vec3,
        out: MutableList<Vec3>,
    ) {
        val h = ctx.targetHeight
        val order = ctx.weights.indices.sortedByDescending { ctx.weights[it] }
        var added = 0
        for (mode in order) {
            if (added >= 2) {
                break
            }
            val basePt = centers[mode].add(0.0, h * 0.50, 0.0)
            val modeFlight = ctx.shooter.solveLaunch(basePt)?.second
            val feet = if (modeFlight != null) {
                ctx.anchors[mode] + ctx.mixture.offsetAt(mode, ctx.age + ctx.totalLead + modeFlight)
                    .add(0.0, ctx.yAdjust[mode], 0.0)
            } else {
                centers[mode]
            }
            val modeBody = feet.add(0.0, h * 0.50, 0.0)
            if (modeBody.distanceToSqr(pBayes) > 0.09) {
                out.add(modeBody)
                out.add(feet.add(0.0, h * 0.68, 0.0))
                added++
            }
        }
    }

    private fun scoreCandidate(
        ctx: AutoBowAiSolverContext,
        targetPt: Vec3,
        visibleWeight: Double,
    ): AutoBowAiAimSolution? {
        val solved = ctx.shooter.solveLaunch(targetPt) ?: return null
        val launchDir = solved.first
        val flightTicks = solved.second
        val rotation = Rotation.fromRotationVec(launchDir)
        val clearFactor = ctx.shooter.spreadClearance(rotation, flightTicks, AutoBowArrowClearance.AIM_SPREAD)
        val impactDir = ctx.shooter.impactDirection(launchDir, flightTicks)
        val dist = targetPt.distanceTo(ctx.shooter.sourcePos)
        val hitProb = if (dist >= 38.0) {
            AutoBowAiMixtureProjection.calibratedGateProbability(ctx, targetPt, impactDir, flightTicks, dist)
        } else {
            AutoBowAiMixtureProjection.expectedHitProbability(ctx, targetPt, impactDir, flightTicks)
        }
        return AutoBowAiAimSolution(
            rotation = rotation,
            hitProbability = hitProb,
            clearFactor = clearFactor,
            distance = dist,
            aimPoint = targetPt,
            flightTicks = flightTicks,
            visibleWeight = visibleWeight,
            context = ctx,
        )
    }

    private fun solveMeanFlightTime(ctx: AutoBowAiSolverContext): Double? {
        val v0 = ctx.shooter.trajectoryInfo.initialVelocity
        if (v0 < 0.1) {
            return null
        }
        val pos0 = AutoBowAiMixtureProjection.weightedMean(
            Array(ctx.mixture.modes) { mode ->
                ctx.anchors[mode] + ctx.mixture.offsetAt(mode, ctx.age + ctx.totalLead)
            },
            ctx.weights,
        )
        val dist = pos0.distanceTo(ctx.shooter.sourcePos)
        val maxT = (dist / v0 * 1.85).coerceIn(2.0, 75.0)
        var bestT = (dist / v0).coerceIn(0.5, maxT)
        var bestErr = Double.MAX_VALUE
        for (i in 0..20) {
            val t = 0.5 + (maxT - 0.5) * i / 20.0
            val pts = Array(ctx.mixture.modes) { mode ->
                ctx.anchors[mode] + ctx.mixture.offsetAt(mode, ctx.age + ctx.totalLead + t)
            }
            val pt = AutoBowAiMixtureProjection.weightedMean(pts, ctx.weights).add(0.0, ctx.targetHeight * 0.5, 0.0)
            val err = abs(ctx.shooter.requiredLaunchVec(pt, t).length() - v0)
            if (err < bestErr) {
                bestErr = err
                bestT = t
            }
        }
        return bestT
    }
}
