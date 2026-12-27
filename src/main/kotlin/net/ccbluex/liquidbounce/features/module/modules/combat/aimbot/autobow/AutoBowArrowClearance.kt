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
import kotlin.math.ceil
import kotlin.math.hypot

internal const val CLEAR_FULL = 0.99

internal enum class AutoBowClearMode {
    ANY,
    RAW_CLEAR,
    FULL_CLEAR,
}

internal class AutoBowSpreadConfig(
    val bottomMargin: Double,
    val topMargin: Double = 0.08,
    val nearSide: Double = 0.06,
    val spreadSlope: Double = 0.011,
    val farCap: Double = 0.19,
)

internal class AutoBowSpreadQuery(
    val source: Vec3,
    val shooterVelocity: Vec3,
    val rotation: Rotation,
    val trajectoryInfo: TrajectoryInfo,
    val flightTicks: Double,
    val spread: AutoBowSpreadConfig,
)

internal object AutoBowArrowClearance {

    private class SegmentContext(
        val level: Level,
        val shooter: Entity,
        val leftX: Double,
        val leftZ: Double,
        val spread: AutoBowSpreadConfig,
    )

    val AIM_SPREAD = AutoBowSpreadConfig(bottomMargin = 0.12)
    val SHOOT_SPREAD = AutoBowSpreadConfig(bottomMargin = 0.08)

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
