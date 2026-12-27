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
import net.minecraft.core.Direction
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import kotlin.math.abs
import kotlin.math.exp

internal data class AutoBowAiAimSolution(
    val rotation: Rotation,
    val hitProbability: Double,
    val clearFactor: Double,
    val distance: Double,
    val aimPoint: Vec3,
    val flightTicks: Double,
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
    val throughWalls: Boolean,
)

internal object AutoBowAiAimSolver {

    fun solve(req: AutoBowAiAimRequest): AutoBowAiAimSolution? {
        val tm = req.targetMixture
        val mix = tm.mixture
        val anchors = Array(mix.modes) { mode -> tm.enemyPos - mix.offsetAt(mode, tm.age) }
        val weights = DoubleArray(mix.modes) { mode -> mix.weight(mode) }
        val origin = tm.originPos
        if (origin != null && tm.age >= 0.5) {
            reweightByObservedMotion(mix, tm.enemyPos - origin, tm.age, weights)
        }
        val ctx = AutoBowAiSolverContext(
            req = req,
            anchors = anchors,
            weights = weights,
            yAdjust = DoubleArray(mix.modes),
        )
        return evaluateCandidates(ctx)
    }

    private fun reweightByObservedMotion(
        mix: MotionMixture,
        obsDelta: Vec3,
        age: Double,
        weights: DoubleArray,
    ) {
        val sample = DoubleArray(7)
        var wSum = 0.0
        for (mode in weights.indices) {
            mix.sampleAt(mode, age, sample)
            val dx = obsDelta.x - sample[0]
            val dy = obsDelta.y - sample[1]
            val dz = obsDelta.z - sample[2]
            val vx = sample[3] * sample[3] + 0.09
            val vy = sample[4] * sample[4] + 0.09
            val vz = sample[5] * sample[5] + 0.09
            val logLike = (-0.5 * (dx * dx / vx + dy * dy / vy + dz * dz / vz)).coerceAtLeast(-3.0)
            weights[mode] *= exp(logLike)
            wSum += weights[mode]
        }
        if (wSum > 1e-9) {
            for (i in weights.indices) {
                weights[i] /= wSum
            }
        }
    }

    private fun evaluateCandidates(ctx: AutoBowAiSolverContext): AutoBowAiAimSolution? {
        var evalFlight = solveMeanFlightTime(ctx) ?: return null
        var centers = Array(ctx.mixture.modes) { mode ->
            ctx.anchors[mode] + ctx.mixture.offsetAt(mode, ctx.age + ctx.totalLead + evalFlight)
        }
        conditionModesOnWorld(ctx, centers)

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
            centers = Array(ctx.mixture.modes) { mode ->
                ctx.anchors[mode] + ctx.mixture.offsetAt(mode, ctx.age + ctx.totalLead + evalFlight)
            }
            for (mode in ctx.weights.indices) {
                ctx.weights[mode] = ctx.mixture.weight(mode)
                ctx.yAdjust[mode] = 0.0
            }
            conditionModesOnWorld(ctx, centers)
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

        val candidates = buildCandidates(
            ctx = ctx,
            centers = centers,
            pBayes = pBayes,
            pGeo = pGeo,
            pMean = pMean,
            uH = AutoBowAiBallistics.horizontalRight(impactDir),
        )
        return selectBestCandidate(ctx, candidates)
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
        val starts = ArrayList<Vec3>(6)
        starts.add(pGeo.add(0.0, hHalf, 0.0))
        starts.add(pMean.add(0.0, hHalf, 0.0))
        val order = ctx.weights.indices.sortedByDescending { ctx.weights[it] }
        for (i in 0 until minOf(4, order.size)) {
            starts.add(centers[order[i]].add(0.0, hHalf, 0.0))
        }
        return proj.optimize(starts)
    }

    private fun conditionModesOnWorld(ctx: AutoBowAiSolverContext, centers: Array<Vec3>) {
        val h = ctx.targetHeight
        var wSum = 0.0
        for (mode in centers.indices) {
            val pt = centers[mode]
            val box = AABB(pt.x - 0.26, pt.y + 0.05, pt.z - 0.26, pt.x + 0.26, pt.y + h - 0.05, pt.z + 0.26)
            if (!ctx.shooter.level.noBlockCollision(ctx.shooter.shooter, box)) {
                adjustCollidingMode(ctx = ctx, centers = centers, mode = mode, pt = pt, box = box)
            }
            wSum += ctx.weights[mode]
        }
        if (wSum > 1e-9) {
            for (i in ctx.weights.indices) {
                ctx.weights[i] /= wSum
            }
        }
    }

    private fun adjustCollidingMode(
        ctx: AutoBowAiSolverContext,
        centers: Array<Vec3>,
        mode: Int,
        pt: Vec3,
        box: AABB,
    ) {
        val level = ctx.shooter.level
        val entity = ctx.shooter.shooter
        val feetBox = AABB(pt.x - 0.16, pt.y + 0.02, pt.z - 0.16, pt.x + 0.16, pt.y + 0.40, pt.z + 0.16)
        val top = level.getBlockCollisions(entity, feetBox)
            .maxOfOrNull { it.max(Direction.Axis.Y) }
        if (top != null && top - pt.y in 0.0..0.38 && level.noBlockCollision(entity, box.move(0.0, top - pt.y, 0.0))) {
            ctx.yAdjust[mode] = top - pt.y
            centers[mode] = Vec3(pt.x, top, pt.z)
        } else if (!level.noBlockCollision(entity, box.move(0.0, 0.55, 0.0))) {
            ctx.weights[mode] *= 0.25
        }
    }

    private fun selectBestCandidate(ctx: AutoBowAiSolverContext, candidates: List<Vec3>): AutoBowAiAimSolution? {
        var bestClear: AutoBowAiAimSolution? = null
        var bestClearScore = -1.0
        var bestAny: AutoBowAiAimSolution? = null
        var bestAnyProb = -1.0

        for (targetPt in candidates) {
            val evaluated = scoreCandidate(ctx, targetPt) ?: continue
            val combined = evaluated.clearFactor * evaluated.hitProbability
            if (evaluated.clearFactor > 0.0 && combined > bestClearScore) {
                bestClearScore = combined
                bestClear = evaluated
            }
            if (evaluated.hitProbability > bestAnyProb) {
                bestAnyProb = evaluated.hitProbability
                bestAny = evaluated
            }
        }
        return bestClear ?: if (ctx.req.throughWalls) bestAny else null
    }

    private fun buildCandidates(
        ctx: AutoBowAiSolverContext,
        centers: Array<Vec3>,
        pBayes: Vec3,
        pGeo: Vec3,
        pMean: Vec3,
        uH: Vec3,
    ): List<Vec3> {
        val h = ctx.targetHeight
        val out = ArrayList<Vec3>(22)
        out.add(pBayes)
        out.add(pBayes.add(0.0, h * 0.09, 0.0))
        out.add(pBayes.add(0.0, h * 0.19, 0.0))
        out.add(pBayes.add(0.0, h * 0.34, 0.0))
        out.add(pBayes.add(0.0, -h * 0.08, 0.0))
        out.add(pBayes.add(0.0, -h * 0.20, 0.0))
        out.add(pBayes.add(0.0, h * 0.04, 0.0).fma(0.18, uH))
        out.add(pBayes.add(0.0, h * 0.04, 0.0).fma(-0.18, uH))
        out.add(pBayes.add(0.0, h * 0.19, 0.0).fma(0.20, uH))
        out.add(pBayes.add(0.0, h * 0.19, 0.0).fma(-0.20, uH))

        val geoBody = pGeo.add(0.0, h * 0.50, 0.0)
        if (geoBody.distanceToSqr(pBayes) > 0.03) {
            out.add(geoBody)
            out.add(pGeo.add(0.0, h * 0.65, 0.0))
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
            if (added >= 3) {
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

    private fun scoreCandidate(ctx: AutoBowAiSolverContext, targetPt: Vec3): AutoBowAiAimSolution? {
        val solved = ctx.shooter.solveLaunch(targetPt) ?: return null
        val launchDir = solved.first
        val flightTicks = solved.second
        val clearFactor = ctx.shooter.clearFactor(launchDir, targetPt, flightTicks)
        val impactDir = ctx.shooter.impactDirection(launchDir, flightTicks)
        val hitProb = AutoBowAiMixtureProjection.expectedHitProbability(ctx, targetPt, impactDir, flightTicks)
        return AutoBowAiAimSolution(
            rotation = Rotation.fromRotationVec(launchDir),
            hitProbability = hitProb,
            clearFactor = clearFactor,
            distance = targetPt.distanceTo(ctx.shooter.sourcePos),
            aimPoint = targetPt,
            flightTicks = flightTicks,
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
