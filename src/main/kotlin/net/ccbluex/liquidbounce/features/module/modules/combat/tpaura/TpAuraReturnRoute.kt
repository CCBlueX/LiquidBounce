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
package net.ccbluex.liquidbounce.features.module.modules.combat.tpaura

import net.ccbluex.agent.math.BlockPos
import net.ccbluex.agent.math.Vec3 as AgentVec3
import net.ccbluex.agent.pathfinder.teleport.Route
import net.ccbluex.agent.pathfinder.terrain.Terrain
import kotlin.math.PI

private val RETREAT_DISTANCES = doubleArrayOf(8.0, 10.0, 12.0, 16.0)

internal fun Terrain.canReturn(
    from: AgentVec3,
    home: AgentVec3,
    outbound: List<AgentVec3>,
    stepLength: Double,
): Boolean = Route.plan(this, reversedPolyline(from, home, outbound), stepLength) != null

internal fun Terrain.planReturn(
    from: AgentVec3,
    home: AgentVec3,
    outbound: List<AgentVec3>,
    stepLength: Double,
): Route? {
    planDetour(reversedPolyline(from, home, outbound), stepLength)?.let { return it }
    retreatPos(from, home)?.let { retreat ->
        planDetour(listOf(from, retreat, home), stepLength)?.let { return it }
    }
    return planDetour(listOf(from, feetOrCenter(BlockPos.containing(home))), stepLength)
}

private fun reversedPolyline(from: AgentVec3, home: AgentVec3, outbound: List<AgentVec3>): List<AgentVec3> {
    val points = ArrayList<AgentVec3>(outbound.size + 2)
    points += from
    for (point in outbound.asReversed()) {
        if (points.last().distanceToSqr(point) > 1.0E-6) {
            points += point
        }
    }
    if (points.last().distanceToSqr(home) > 1.0E-6) {
        points += home
    }
    return points
}

internal fun Terrain.retreatPos(from: AgentVec3, home: AgentVec3): AgentVec3? =
    ringRetreatPos(from, home) ?: nearbyRetreatPos(from)

private fun Terrain.ringRetreatPos(from: AgentVec3, home: AgentVec3): AgentVec3? {
    val delta = home.subtract(from).horizontal()
    val forward = if (delta.lengthSqr() > 1.0E-8) delta.normalize() else AgentVec3(0.0, 0.0, 1.0)

    for (distance in RETREAT_DISTANCES) {
        for (step in 0 until 8) {
            val angle = step * (PI * 2.0 / 8)
            val direction = forward.yRot((-angle).toFloat())
            feet(BlockPos.containing(from.add(direction.scale(distance))))?.let { return it }
        }
    }
    return null
}

private fun Terrain.nearbyRetreatPos(from: AgentVec3): AgentVec3? {
    val origin = BlockPos.containing(from)
    for (dx in -8..8) {
        for (dz in -8..8) {
            if (dx == 0 && dz == 0) continue
            for (dy in 2 downTo -2) {
                val feet = feet(origin.offset(dx, dy, dz)) ?: continue
                if (feet.distanceTo(from) >= 4.0) return feet
            }
        }
    }
    return null
}
