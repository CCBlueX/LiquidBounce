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
import net.minecraft.world.level.ClipContext
import net.minecraft.world.level.Level
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.pow

private const val MAX_SOLVE_TICKS = 42
internal const val CLEAR_FULL = 0.99

internal enum class AutoBowClearMode {
    ANY,
    RAW_CLEAR,
    FULL_CLEAR,
}

internal class AutoBowArrowSolution(
    val rotation: Rotation,
    val flightTicks: Double,
    val heightOffset: Double,
)

internal class AutoBowSpreadConfig(
    val bottomMargin: Double,
    val topMargin: Double = 0.08,
    val nearSide: Double = 0.06,
    val spreadSlope: Double = 0.011,
    val farCap: Double = 0.19,
)

internal class AutoBowArrowRequest(
    val source: Vec3,
    val shooterVelocity: Vec3,
    val path: AutoBowPredictedPath,
    val lead: Double,
    val trajectoryInfo: TrajectoryInfo,
    val clearMode: AutoBowClearMode,
)

internal class AutoBowSpreadQuery(
    val source: Vec3,
    val shooterVelocity: Vec3,
    val rotation: Rotation,
    val trajectoryInfo: TrajectoryInfo,
    val flightTicks: Double,
    val spread: AutoBowSpreadConfig,
)

internal object AutoBowArrowSolver {

    private class SegmentContext(
        val level: Level,
        val shooter: Entity,
        val leftX: Double,
        val leftZ: Double,
        val spread: AutoBowSpreadConfig,
    )

    val AIM_SPREAD = AutoBowSpreadConfig(bottomMargin = 0.12)
    val SHOOT_SPREAD = AutoBowSpreadConfig(bottomMargin = 0.08)

    fun solveBestAim(
        level: Level,
        shooter: Entity,
        request: AutoBowArrowRequest,
    ): AutoBowArrowSolution? {
        val p0 = request.path.positionAt(request.lead)
        val dx0 = p0.x - request.source.x
        val dz0 = p0.z - request.source.z
        val dh0 = hypot(dx0, dz0)
        val leftX = if (dh0 > 1.0E-4) -dz0 / dh0 else 1.0
        val leftZ = if (dh0 > 1.0E-4) dx0 / dh0 else 0.0
        val defaultH = if (request.path.isSneaking) 0.75 else 0.90
        val probes = buildProbes(request.path, defaultH)

        var fallback: AutoBowArrowSolution? = null
        var rawClearFallback: AutoBowArrowSolution? = null
        var bestClear: AutoBowArrowSolution? = null
        var bestClearProb = -1.0

        for (i in probes.indices) {
            val probe = probes[i]
            val sol = solveDiscreteAim(
                request = request,
                offset = Vec3(leftX * probe[1], probe[0], leftZ * probe[1]),
            ) ?: continue
            if (fallback == null) {
                fallback = sol
            }
            val clear = spreadClearance(
                level,
                shooter,
                AutoBowSpreadQuery(
                    source = request.source,
                    shooterVelocity = request.shooterVelocity,
                    rotation = sol.rotation,
                    trajectoryInfo = request.trajectoryInfo,
                    flightTicks = sol.flightTicks,
                    spread = AIM_SPREAD,
                ),
            )
            if (clear >= CLEAR_FULL) {
                if (i == 0) {
                    return sol
                }
                val prob = probeHitProbability(request, sol, defaultH)
                if (prob > bestClearProb) {
                    bestClearProb = prob
                    bestClear = sol
                }
            } else if (rawClearFallback == null && clear > 0.0) {
                rawClearFallback = sol
            }
        }
        return bestClear ?: when (request.clearMode) {
            AutoBowClearMode.FULL_CLEAR -> null
            AutoBowClearMode.RAW_CLEAR -> rawClearFallback
            AutoBowClearMode.ANY -> rawClearFallback ?: fallback
        }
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
            if (residualNormSqr(request, offset, mid) > 0.0) {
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

    fun horizontalRight(dir: Vec3): Vec3 {
        val flat = hypot(dir.x, dir.z)
        return if (flat > 1.0E-6) Vec3(-dir.z / flat, 0.0, dir.x / flat) else Vec3(1.0, 0.0, 0.0)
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

    fun spreadClearance(
        level: Level,
        shooter: Entity,
        query: AutoBowSpreadQuery,
    ): Double {
        var pos = query.source
        var vel = query.rotation.directionVector.scale(query.trajectoryInfo.initialVelocity)
            .add(query.shooterVelocity)
        val horizVel = hypot(vel.x, vel.z)
        val seg = SegmentContext(
            level = level,
            shooter = shooter,
            leftX = if (horizVel > 1.0E-4) -vel.z / horizVel else 1.0,
            leftZ = if (horizVel > 1.0E-4) vel.x / horizVel else 0.0,
            spread = query.spread,
        )
        val steps = ceil(query.flightTicks).toInt().coerceIn(1, MAX_SOLVE_TICKS)
        var okMask = 15

        for (step in 1..steps) {
            val next = if (step == steps) {
                pos.add(vel.scale((query.flightTicks - (steps - 1)).coerceAtLeast(0.1)))
            } else {
                pos.add(vel)
            }
            if (!isSightClear(level, shooter, pos, next)) {
                return 0.0
            }
            if (step >= 2 && okMask != 0) {
                okMask = updateSpreadMask(seg = seg, pos = pos, next = next, step = step, okMask = okMask)
            }
            pos = next
            vel = Vec3(
                vel.x * query.trajectoryInfo.drag,
                vel.y * query.trajectoryInfo.drag - query.trajectoryInfo.gravity,
                vel.z * query.trajectoryInfo.drag,
            )
        }
        return 0.36 + 0.16 * Integer.bitCount(okMask)
    }

    fun isSightClear(level: Level, shooter: Entity, from: Vec3, to: Vec3): Boolean =
        level.clip(ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, shooter)).type ==
            HitResult.Type.MISS

    private fun findRootBracket(request: AutoBowArrowRequest, offset: Vec3): Pair<Double, Double>? {
        var tPrev = 0.5
        if (residualNormSqr(request, offset, tPrev) <= 0.0) {
            return 0.1 to tPrev
        }
        for (step in 2..MAX_SOLVE_TICKS) {
            val tCur = step.toDouble()
            if (residualNormSqr(request, offset, tCur) <= 0.0) {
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

    private fun residualNormSqr(request: AutoBowArrowRequest, offset: Vec3, ticks: Double): Double =
        requiredDirection(request, offset, ticks).lengthSqr() - 1.0

    private fun updateSpreadMask(
        seg: SegmentContext,
        pos: Vec3,
        next: Vec3,
        step: Int,
        okMask: Int,
    ): Int {
        var mask = okMask
        val sp = seg.spread
        val scaled = if (sp.spreadSlope > 0.0 && step >= 5) minOf(sp.farCap, sp.spreadSlope * step) else 0.0
        val bm = maxOf(sp.bottomMargin, scaled)
        val tm = if (sp.topMargin > 0.0) maxOf(sp.topMargin, scaled) else 0.0
        val sm = maxOf(sp.nearSide, scaled)

        if (mask and 1 != 0 && bm > 0.0 &&
            !isSightClear(seg.level, seg.shooter, pos.subtract(0.0, bm, 0.0), next.subtract(0.0, bm, 0.0))
        ) {
            mask = mask and 1.inv()
        }
        if (mask and 2 != 0 && tm > 0.0 &&
            !isSightClear(seg.level, seg.shooter, pos.add(0.0, tm, 0.0), next.add(0.0, tm, 0.0))
        ) {
            mask = mask and 2.inv()
        }
        if (sm > 0.0) {
            mask = updateLateralMask(seg = seg, pos = pos, next = next, side = sm, okMask = mask)
        }
        return mask
    }

    private fun updateLateralMask(
        seg: SegmentContext,
        pos: Vec3,
        next: Vec3,
        side: Double,
        okMask: Int,
    ): Int {
        var mask = okMask
        val sx = seg.leftX * side
        val sz = seg.leftZ * side
        if (mask and 4 != 0 && !isSightClear(seg.level, seg.shooter, pos.add(sx, 0.0, sz), next.add(sx, 0.0, sz))) {
            mask = mask and 4.inv()
        }
        if (mask and 8 != 0 &&
            !isSightClear(seg.level, seg.shooter, pos.subtract(sx, 0.0, sz), next.subtract(sx, 0.0, sz))
        ) {
            mask = mask and 8.inv()
        }
        return mask
    }
}
