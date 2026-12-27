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

import net.ccbluex.liquidbounce.features.module.modules.movement.ModuleFreeze
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.render.trajectory.TrajectoryInfo
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec3
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sqrt

internal class AutoBowAiShooterState(
    val level: Level,
    val shooter: Entity,
    val eyePos: Vec3,
    val inheritedVel: Vec3,
    val trajectoryInfo: TrajectoryInfo,
) {
    val sourcePos: Vec3 = Vec3(eyePos.x, eyePos.y - 0.1f.toDouble(), eyePos.z)

    companion object {
        fun create(
            level: Level,
            shooter: LivingEntity,
            trajectoryInfo: TrajectoryInfo,
            eyePos: Vec3,
        ): AutoBowAiShooterState {
            val inheritedVel = if (trajectoryInfo.copiesPlayerVelocity && !ModuleFreeze.running) {
                Vec3(
                    shooter.deltaMovement.x,
                    if (shooter.onGround()) 0.0 else shooter.deltaMovement.y,
                    shooter.deltaMovement.z,
                )
            } else {
                Vec3.ZERO
            }
            return AutoBowAiShooterState(
                level = level,
                shooter = shooter,
                eyePos = eyePos,
                inheritedVel = inheritedVel,
                trajectoryInfo = trajectoryInfo,
            )
        }
    }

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

    fun spreadClearance(rotation: Rotation, flightTicks: Double, spread: AutoBowSpreadConfig): Double =
        AutoBowArrowClearance.spreadClearance(
            level = level,
            shooter = shooter,
            query = AutoBowSpreadQuery(
                source = sourcePos,
                shooterVelocity = inheritedVel,
                rotation = rotation,
                trajectoryInfo = trajectoryInfo,
                flightTicks = flightTicks,
                spread = spread,
            ),
        )

    fun arrowPositionAt(rotation: Rotation, flightTicks: Double): Vec3 =
        AutoBowArrowSolver.arrowPositionAt(
            source = sourcePos,
            shooterVelocity = inheritedVel,
            rotation = rotation,
            trajectoryInfo = trajectoryInfo,
            flightTicks = flightTicks,
        )

    private fun bracketFlightTime(targetPt: Vec3, dist: Double, v0: Double): Pair<Double, Double>? {
        val maxT = (dist / v0 * 1.9 + 2.0).coerceIn(2.0, 80.0)
        var prevT = 0.5
        if (requiredLaunchVec(targetPt, prevT).length() <= v0) {
            return 0.1 to prevT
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
}

internal object AutoBowAiBallistics {

    fun horizontalRight(dir: Vec3): Vec3 {
        val len = sqrt(dir.x * dir.x + dir.z * dir.z)
        return if (len > 1e-6) Vec3(-dir.z / len, 0.0, dir.x / len) else Vec3(1.0, 0.0, 0.0)
    }

    fun spreadVariance(info: TrajectoryInfo, flightTicks: Double): Double {
        val std = AutoBowArrowSolver.arrowReach(info.drag, flightTicks) * info.initialVelocity * 0.0070331
        return std * std
    }
}
