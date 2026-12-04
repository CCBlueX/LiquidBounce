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
package net.ccbluex.liquidbounce.gametest

import net.ccbluex.agent.simulation.PositionExtrapolation
import net.minecraft.world.phys.Vec3
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.sin

private const val MC_JUMP_VELOCITY = 0.42
private const val MC_PLAYER_GRAVITY = 0.08
private const val MC_PLAYER_DRAG_Y = 0.98

internal fun linearExtrapolation(basePos: Vec3, velocityPerTick: Vec3): PositionExtrapolation {
    return PositionExtrapolation { ticks ->
        basePos.add(
            velocityPerTick.x * ticks,
            velocityPerTick.y * ticks,
            velocityPerTick.z * ticks,
        )
    }
}

/**
 * Exact discrete Minecraft jump parabola (initial vy = 0.42, gravity = 0.08, drag = 0.98)
 * with constant horizontal velocity and landing on [basePos.y].
 */
internal fun jumpExtrapolation(basePos: Vec3, horizVelocity: Vec3): PositionExtrapolation {
    val maxTicks = MAX_FLIGHT_TICKS
    val positions = ArrayList<Vec3>(maxTicks + 1)
    var x = basePos.x
    var y = basePos.y
    var z = basePos.z
    var vy = MC_JUMP_VELOCITY
    positions += Vec3(x, y, z)
    for (t in 1..maxTicks) {
        x += horizVelocity.x
        z += horizVelocity.z
        y += vy
        if (y <= basePos.y) {
            y = basePos.y
            vy = MC_JUMP_VELOCITY
        } else {
            vy = (vy - MC_PLAYER_GRAVITY) * MC_PLAYER_DRAG_Y
        }
        positions += Vec3(x, y, z)
    }
    return sampledExtrapolation(positions)
}

/**
 * Exact discrete Minecraft free-fall trajectory (gravity = 0.08, drag = 0.98)
 * with constant horizontal velocity, stopping at [floorY].
 */
internal fun fallExtrapolation(basePos: Vec3, horizVelocity: Vec3, floorY: Double): PositionExtrapolation {
    val maxTicks = MAX_FLIGHT_TICKS
    val positions = ArrayList<Vec3>(maxTicks + 1)
    var x = basePos.x
    var y = basePos.y
    var z = basePos.z
    var vy = 0.0
    positions += Vec3(x, y, z)
    for (t in 1..maxTicks) {
        x += horizVelocity.x
        z += horizVelocity.z
        if (y > floorY) {
            vy = (vy - MC_PLAYER_GRAVITY) * MC_PLAYER_DRAG_Y
            y = max(floorY, y + vy)
        }
        positions += Vec3(x, y, z)
    }
    return sampledExtrapolation(positions)
}

/**
 * Curved circular strafe path around a center point (tests non-linear curved extrapolation).
 */
internal fun circleStrafeExtrapolation(
    basePos: Vec3,
    radius: Double,
    angularSpeedRadPerTick: Double,
): PositionExtrapolation {
    val center = Vec3(basePos.x, basePos.y, basePos.z + radius)
    return PositionExtrapolation { ticks ->
        val angle = angularSpeedRadPerTick * ticks
        Vec3(
            center.x + sin(angle) * radius,
            center.y,
            center.z - cos(angle) * radius,
        )
    }
}

/**
 * Sharp zig-zag strafe reversing direction every [periodTicks] ticks.
 */
internal fun zigZagExtrapolation(basePos: Vec3, speed: Double, periodTicks: Int): PositionExtrapolation {
    val positions = ArrayList<Vec3>(MAX_FLIGHT_TICKS + 1)
    var x = basePos.x
    positions += basePos
    for (t in 1..MAX_FLIGHT_TICKS) {
        val dir = if (((t - 1) / periodTicks) % 2 == 0) 1.0 else -1.0
        x += speed * dir
        positions += Vec3(x, basePos.y, basePos.z)
    }
    return sampledExtrapolation(positions)
}

private fun sampledExtrapolation(samples: List<Vec3>): PositionExtrapolation {
    return PositionExtrapolation { ticks ->
        if (ticks <= 0.0) return@PositionExtrapolation samples.first()
        val lastIdx = samples.lastIndex
        if (ticks >= lastIdx) return@PositionExtrapolation samples[lastIdx]
        val lo = floor(ticks).toInt()
        val hi = (lo + 1).coerceAtMost(lastIdx)
        val frac = ticks - lo
        val a = samples[lo]
        val b = samples[hi]
        Vec3(
            a.x + (b.x - a.x) * frac,
            a.y + (b.y - a.y) * frac,
            a.z + (b.z - a.z) * frac,
        )
    }
}
