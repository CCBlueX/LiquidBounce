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

import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.render.trajectory.TrajectoryInfo
import net.minecraft.world.entity.Entity
import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec3
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.pow

internal const val MAX_SOLVE_TICKS = 42

internal class AutoBowArrowSolution(
    val rotation: Rotation,
    val flightTicks: Double,
    val heightOffset: Double,
)

internal class AutoBowArrowRequest(
    val source: Vec3,
    val shooterVelocity: Vec3,
    val path: AutoBowPredictedPath,
    val lead: Double,
    val trajectoryInfo: TrajectoryInfo,
    val clearMode: AutoBowClearMode,
)

internal object AutoBowArrowSolver {

    private class ProbeAccumulator(
        val leftX: Double,
        val leftZ: Double,
        val defaultH: Double,
    ) {
        var fallback: AutoBowArrowSolution? = null
        var rawClearFallback: AutoBowArrowSolution? = null
        var bestClear: AutoBowArrowSolution? = null
        var bestClearProb: Double = -1.0
    }

    fun solveBestAim(
        level: Level,
        shooter: Entity,
        request: AutoBowArrowRequest,
    ): AutoBowArrowSolution? {
        val p0 = request.path.positionAt(request.lead)
        val dx0 = p0.x - request.source.x
        val dz0 = p0.z - request.source.z
        val dh0 = hypot(dx0, dz0)
        val acc = ProbeAccumulator(
            leftX = if (dh0 > 1.0E-4) -dz0 / dh0 else 1.0,
            leftZ = if (dh0 > 1.0E-4) dx0 / dh0 else 0.0,
            defaultH = if (request.path.isSneaking) 0.75 else 0.90,
        )
        val probes = buildProbes(request.path, acc.defaultH)

        for (i in probes.indices) {
            evaluateProbe(
                level = level,
                shooter = shooter,
                request = request,
                probe = probes[i],
                index = i,
                acc = acc,
            )?.let { return it }
        }
        return acc.bestClear ?: when (request.clearMode) {
            AutoBowClearMode.FULL_CLEAR -> null
            AutoBowClearMode.RAW_CLEAR -> acc.rawClearFallback
            AutoBowClearMode.ANY -> acc.rawClearFallback ?: acc.fallback
        }
    }

    private fun evaluateProbe(
        level: Level,
        shooter: Entity,
        request: AutoBowArrowRequest,
        probe: DoubleArray,
        index: Int,
        acc: ProbeAccumulator,
    ): AutoBowArrowSolution? {
        val sol = solveDiscreteAim(
            request = request,
            offset = Vec3(acc.leftX * probe[1], probe[0], acc.leftZ * probe[1]),
        ) ?: return null
        if (acc.fallback == null) {
            acc.fallback = sol
        }
        val clear = AutoBowArrowClearance.spreadClearance(
            level,
            shooter,
            AutoBowSpreadQuery(
                source = request.source,
                shooterVelocity = request.shooterVelocity,
                rotation = sol.rotation,
                trajectoryInfo = request.trajectoryInfo,
                flightTicks = sol.flightTicks,
                spread = AutoBowArrowClearance.AIM_SPREAD,
            ),
        )
        if (clear >= CLEAR_FULL) {
            if (index == 0) {
                return sol
            }
            val prob = probeHitProbability(request, sol, acc.defaultH)
            if (prob > acc.bestClearProb) {
                acc.bestClearProb = prob
                acc.bestClear = sol
            }
        } else if (acc.rawClearFallback == null && clear > 0.0) {
            acc.rawClearFallback = sol
        }
        return null
    }

    private fun buildProbes(path: AutoBowPredictedPath, defaultH: Double): Array<DoubleArray> {
        val baseH = if (path.applyStaticLift) defaultH + 0.10 else defaultH
        val sideH = maxOf(if (path.isSneaking) 0.80 else 0.95, baseH)
        return if (path.isSneaking) {
            arrayOf(
                doubleArrayOf(baseH, 0.0),
                doubleArrayOf(1.02, 0.0),
                doubleArrayOf(1.22, 0.0),
                doubleArrayOf(sideH, 0.20),
                doubleArrayOf(sideH, -0.20),
                doubleArrayOf(0.55, 0.0),
            )
        } else {
            arrayOf(
                doubleArrayOf(baseH, 0.0),
                doubleArrayOf(maxOf(1.18, baseH + 0.16), 0.0),
                doubleArrayOf(1.38, 0.0),
                doubleArrayOf(sideH, 0.20),
                doubleArrayOf(sideH, -0.20),
                doubleArrayOf(1.22, 0.22),
                doubleArrayOf(1.22, -0.22),
                doubleArrayOf(0.62, 0.0),
            )
        }
    }

    private fun probeHitProbability(
        request: AutoBowArrowRequest,
        sol: AutoBowArrowSolution,
        defaultH: Double,
    ): Double {
        val arrival = arrowPositionAt(
            source = request.source,
            shooterVelocity = request.shooterVelocity,
            rotation = sol.rotation,
            trajectoryInfo = request.trajectoryInfo,
            flightTicks = sol.flightTicks,
        )
        return request.path.hitProbabilityAtPoint(
            arrival.subtract(0.0, defaultH, 0.0),
            request.lead + sol.flightTicks,
        )
    }

    fun solveDiscreteAim(
        request: AutoBowArrowRequest,
        offset: Vec3,
    ): AutoBowArrowSolution? {
        if (request.trajectoryInfo.initialVelocity < 0.1) {
            return null
        }
        val bracket = findRootBracket(request, offset) ?: return null
        var tLo = bracket.first
        var tHi = bracket.second
        repeat(18) {
            val mid = 0.5 * (tLo + tHi)
            if (requiredDirection(request, offset, mid).lengthSqr() - 1.0 > 0.0) {
                tLo = mid
            } else {
                tHi = mid
            }
        }
        val tSol = 0.5 * (tLo + tHi)
        val rawDir = requiredDirection(request, offset, tSol)
        val len = rawDir.length()
        if (!len.isFinite() || abs(len - 1.0) > 0.05) {
            return null
        }
        return AutoBowArrowSolution(
            rotation = Rotation.fromRotationVec(rawDir.scale(1.0 / len)),
            flightTicks = tSol,
            heightOffset = offset.y,
        )
    }

    fun arrowReach(drag: Double, ticks: Double): Double =
        if (abs(1.0 - drag) < 1.0E-9) ticks else (1.0 - drag.pow(ticks)) / (1.0 - drag)

    fun arrowDrop(drag: Double, gravity: Double, ticks: Double): Double =
        if (abs(1.0 - drag) < 1.0E-9) {
            0.5 * gravity * ticks * ticks
        } else {
            gravity * (ticks - arrowReach(drag, ticks)) / (1.0 - drag)
        }

    fun arrowPositionAt(
        source: Vec3,
        shooterVelocity: Vec3,
        rotation: Rotation,
        trajectoryInfo: TrajectoryInfo,
        flightTicks: Double,
    ): Vec3 {
        val reach = arrowReach(trajectoryInfo.drag, flightTicks)
        val drop = arrowDrop(trajectoryInfo.drag, trajectoryInfo.gravity, flightTicks)
        val vel = rotation.directionVector.scale(trajectoryInfo.initialVelocity).add(shooterVelocity)
        return Vec3(
            source.x + vel.x * reach,
            source.y + vel.y * reach - drop,
            source.z + vel.z * reach,
        )
    }

    private fun findRootBracket(request: AutoBowArrowRequest, offset: Vec3): Pair<Double, Double>? {
        var tPrev = 0.5
        if (requiredDirection(request, offset, tPrev).lengthSqr() - 1.0 <= 0.0) {
            return 0.1 to tPrev
        }
        for (step in 2..MAX_SOLVE_TICKS) {
            val tCur = step.toDouble()
            if (requiredDirection(request, offset, tCur).lengthSqr() - 1.0 <= 0.0) {
                return tPrev to tCur
            }
            tPrev = tCur
        }
        return null
    }

    private fun requiredDirection(request: AutoBowArrowRequest, offset: Vec3, ticks: Double): Vec3 {
        val target = request.path.positionAt(request.lead + ticks).add(offset)
        val reach = arrowReach(request.trajectoryInfo.drag, ticks)
        val drop = arrowDrop(request.trajectoryInfo.drag, request.trajectoryInfo.gravity, ticks)
        val invV0 = 1.0 / request.trajectoryInfo.initialVelocity
        val vx = (target.x - request.source.x) / reach - request.shooterVelocity.x
        val vy = (target.y - request.source.y + drop) / reach - request.shooterVelocity.y
        val vz = (target.z - request.source.z) / reach - request.shooterVelocity.z
        return Vec3(vx * invV0, vy * invV0, vz * invV0)
    }
}
