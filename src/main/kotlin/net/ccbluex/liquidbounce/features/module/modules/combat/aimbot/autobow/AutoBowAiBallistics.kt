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

import net.ccbluex.liquidbounce.utils.math.fma
import net.ccbluex.liquidbounce.utils.math.minus
import net.ccbluex.liquidbounce.utils.render.trajectory.TrajectoryInfo
import net.minecraft.core.BlockPos
import net.minecraft.world.entity.Entity
import net.minecraft.world.level.ClipContext
import net.minecraft.world.level.Level
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sqrt

private const val INNER_SPREAD_RAD = 0.010
private const val OUTER_SPREAD_RAD = 0.017

internal class AutoBowAiShooterState(
    val level: Level,
    val shooter: Entity,
    val eyePos: Vec3,
    val inheritedVel: Vec3,
    val trajectoryInfo: TrajectoryInfo,
) {
    val sourcePos: Vec3 = Vec3(eyePos.x, eyePos.y - 0.1f.toDouble(), eyePos.z)

    private class RayBasis(
        val dir: Vec3,
        val uH: Vec3,
        val uV: Vec3,
        val targetPt: Vec3,
        val flightTicks: Double,
    )

    fun solveLaunch(targetPt: Vec3): Pair<Vec3, Double>? {
        val v0 = trajectoryInfo.initialVelocity
        val dist = targetPt.distanceTo(sourcePos)
        if (v0 < 0.1 || dist < 0.2) {
            return null
        }
        val bracket = bracketFlightTime(targetPt, dist, v0) ?: return null
        var lo = bracket.first
        var hi = bracket.second
        repeat(16) {
            val mid = 0.5 * (lo + hi)
            if (requiredLaunchVec(targetPt, mid).length() <= v0) {
                hi = mid
            } else {
                lo = mid
            }
        }
        val tHit = 0.5 * (lo + hi)
        val launchVec = requiredLaunchVec(targetPt, tHit)
        val len = launchVec.length()
        if (len < 1e-6 || abs(len - v0) > v0 * 0.08) {
            return null
        }
        return launchVec.scale(1.0 / len) to tHit
    }

    fun requiredLaunchVec(targetPt: Vec3, ticks: Double): Vec3 {
        val reach = AutoBowArrowSolver.arrowReach(trajectoryInfo.drag, ticks)
        val drop = AutoBowArrowSolver.arrowDrop(trajectoryInfo.drag, trajectoryInfo.gravity, ticks)
        val dx = (targetPt.x - sourcePos.x) / reach - inheritedVel.x
        val dy = (targetPt.y - sourcePos.y + drop) / reach - inheritedVel.y
        val dz = (targetPt.z - sourcePos.z) / reach - inheritedVel.z
        return Vec3(dx, dy, dz)
    }

    fun impactDirection(launchDir: Vec3, ticks: Double): Vec3 {
        val info = trajectoryInfo
        val dragPow = info.drag.pow(ticks)
        val reach = AutoBowArrowSolver.arrowReach(info.drag, ticks)
        val vx = (launchDir.x * info.initialVelocity + inheritedVel.x) * dragPow
        val vy = (launchDir.y * info.initialVelocity + inheritedVel.y) * dragPow - info.gravity * reach
        val vz = (launchDir.z * info.initialVelocity + inheritedVel.z) * dragPow
        val len = sqrt(vx * vx + vy * vy + vz * vz)
        return if (len > 1e-6) Vec3(vx / len, vy / len, vz / len) else launchDir
    }

    fun clearFactor(launchDir: Vec3, targetPt: Vec3, flightTicks: Double): Double {
        if (!isSegmentClear(launchDir, targetPt, flightTicks, 0.18)) {
            return 0.0
        }
        val dist = targetPt.distanceTo(sourcePos).coerceAtLeast(3.0)
        val innerAngle = maxOf(INNER_SPREAD_RAD, 0.09 / dist)
        val outerAngle = maxOf(OUTER_SPREAD_RAD, 0.16 / dist)
        val uH = AutoBowAiBallistics.horizontalRight(launchDir)
        val basis = RayBasis(
            dir = launchDir,
            uH = uH,
            uV = launchDir.cross(uH),
            targetPt = targetPt,
            flightTicks = flightTicks,
        )
        return 0.40 + ringClearance(basis, innerAngle, 0.11) + ringClearance(basis, outerAngle, 0.04)
    }

    private fun bracketFlightTime(targetPt: Vec3, dist: Double, v0: Double): Pair<Double, Double>? {
        val maxT = (dist / v0 * 1.9 + 2.0).coerceIn(2.0, 80.0)
        var prevT = 0.5
        if (requiredLaunchVec(targetPt, prevT).length() <= v0) {
            return prevT to prevT
        }
        for (i in 1..28) {
            val t = 0.5 + (maxT - 0.5) * i / 28.0
            if (requiredLaunchVec(targetPt, t).length() <= v0) {
                return prevT to t
            }
            prevT = t
        }
        return null
    }

    private fun ringClearance(basis: RayBasis, angle: Double, weight: Double): Double {
        var score = 0.0
        val dirs = arrayOf(
            basis.dir.fma(angle, basis.uV).normalize(),
            basis.dir.fma(-angle, basis.uV).normalize(),
            basis.dir.fma(angle, basis.uH).normalize(),
            basis.dir.fma(-angle, basis.uH).normalize(),
        )
        for (ray in dirs) {
            if (isSegmentClear(ray, basis.targetPt, basis.flightTicks, 0.08)) {
                score += weight
            }
        }
        return score
    }

    private fun isSegmentClear(dir: Vec3, targetPt: Vec3, flightTicks: Double, frontSlack: Double): Boolean {
        val info = trajectoryInfo
        val toTarget = targetPt - sourcePos
        val targetDist = toTarget.length()
        if (targetDist < 0.4) {
            return true
        }
        val rayAxis = toTarget.scale(1.0 / targetDist)
        var pos = sourcePos
        var vx = dir.x * info.initialVelocity + inheritedVel.x
        var vy = dir.y * info.initialVelocity + inheritedVel.y
        var vz = dir.z * info.initialVelocity + inheritedVel.z
        val maxStep = minOf(80, ceil(flightTicks).toInt() + 1)
        val mutablePos = BlockPos.MutableBlockPos()

        for (step in 1..maxStep) {
            val next = Vec3(pos.x + vx, pos.y + vy, pos.z + vz)
            val hit = level.clip(
                ClipContext(pos, next, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, shooter),
            )
            if (hit.type != HitResult.Type.MISS) {
                return (hit.location - sourcePos).dot(rayAxis) >= targetDist - frontSlack
            }
            if ((next - sourcePos).dot(rayAxis) >= targetDist - 0.12) {
                return true
            }
            val drag = if (!level.getBlockState(mutablePos.set(next.x, next.y, next.z)).fluidState.isEmpty) {
                info.dragInWater
            } else {
                info.drag
            }
            vx *= drag
            vy = vy * drag - info.gravity
            vz *= drag
            pos = next
        }
        return true
    }
}

internal object AutoBowAiBallistics {

    fun horizontalRight(dir: Vec3): Vec3 {
        val flat = hypot(dir.x, dir.z)
        return if (flat > 1.0E-6) Vec3(-dir.z / flat, 0.0, dir.x / flat) else Vec3(1.0, 0.0, 0.0)
    }

    fun spreadVariance(info: TrajectoryInfo, flightTicks: Double): Double {
        val std = AutoBowArrowSolver.arrowReach(info.drag, flightTicks) * info.initialVelocity * 0.0070331
        return std * std
    }
}
