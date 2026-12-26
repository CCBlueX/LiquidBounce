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
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

private val SIDE_OFFSETS: List<Pair<Double, Double>> = buildList {
    for (distance in doubleArrayOf(2.0, 4.0, 6.0)) {
        add(distance to 0.0)
        add(-distance to 0.0)
        add(0.0 to distance)
        add(0.0 to -distance)
        add(distance to distance)
        add(distance to -distance)
        add(-distance to distance)
        add(-distance to -distance)
    }
}

private val DETOUR_LIFTS = doubleArrayOf(3.0, 6.0)
private val DETOUR_SIDES = doubleArrayOf(2.0, 4.0)

internal fun Terrain.feetOrCenter(pos: BlockPos): AgentVec3 =
    feet(pos) ?: AgentVec3(pos.x + 0.5, pos.y.toDouble(), pos.z + 0.5)

internal fun Terrain.feetAt(pos: BlockPos, requireSupport: Boolean): AgentVec3? =
    feet(pos) ?: if (requireSupport) {
        null
    } else {
        AgentVec3(pos.x + 0.5, pos.y.toDouble(), pos.z + 0.5).takeIf { isClear(box(it)) }
    }

internal fun Terrain.planDirect(
    origin: AgentVec3,
    goals: List<BlockPos>,
    stepLength: Double,
    maxLength: Double,
): Route? {
    val targets = goals.asSequence()
        .take(6)
        .map { feetOrCenter(it) }
        .filter { origin.distanceTo(it) <= maxLength }
        .toList()

    return planStraight(origin, targets, stepLength)
        ?: planLateral(origin, targets, stepLength, lift = false)
        ?: planLateral(origin, targets, stepLength, lift = true)
        ?: targets.firstNotNullOfOrNull { planMinimalLift(listOf(origin), it, stepLength) }
}

private fun Terrain.planStraight(origin: AgentVec3, targets: List<AgentVec3>, stepLength: Double): Route? {
    for (feet in targets) {
        if (feet.y - origin.y <= 1.5) {
            planDetour(listOf(origin, feet), stepLength)?.let { return it }
        }
    }
    return null
}

private fun Terrain.planLateral(
    origin: AgentVec3,
    targets: List<AgentVec3>,
    stepLength: Double,
    lift: Boolean,
): Route? {
    for (i in 0 until min(3, targets.size)) {
        val feet = targets[i]
        for ((dx, dz) in SIDE_OFFSETS) {
            val side = AgentVec3(origin.x + dx, origin.y, origin.z + dz)
            val route = if (lift) {
                planMinimalLift(listOf(origin, side), feet, stepLength)
            } else {
                planDetour(listOf(origin, side, feet), stepLength)
            }
            if (route != null) return route
        }
    }
    return null
}

internal fun Terrain.planDetour(polyline: List<AgentVec3>, stepLength: Double): Route? {
    val points = polyline.toMutableList()
    for (attempt in 0..3) {
        val route = Route.plan(this, points, stepLength) ?: return null
        val bad = firstBlockedStep(route) ?: return route
        if (attempt == 3) return null

        val step = route.steps[bad]
        val from = if (bad == 0) route.start else route.steps[bad - 1].position
        val anchor = from.lerp(step.position, 0.5)
        val insertAt = (step.segment + 1).coerceIn(0, points.size)
        val via = detourCandidates(anchor).firstOrNull { candidate ->
            val trial = points.toMutableList().apply { add(insertAt, candidate) }
            val trialRoute = Route.plan(this, trial, stepLength) ?: return@firstOrNull false
            firstBlockedStep(trialRoute) == null
        } ?: return null

        points.add(insertAt, via)
    }
    return null
}

private fun detourCandidates(anchor: AgentVec3): List<AgentVec3> = buildList {
    for (lift in DETOUR_LIFTS) {
        add(anchor.add(0.0, lift, 0.0))
    }
    for (offset in DETOUR_SIDES) {
        add(anchor.add(offset, 0.0, 0.0))
        add(anchor.add(-offset, 0.0, 0.0))
        add(anchor.add(0.0, 0.0, offset))
        add(anchor.add(0.0, 0.0, -offset))
    }
}

private fun Terrain.planMinimalLift(prefix: List<AgentVec3>, feet: AgentVec3, stepLength: Double): Route? {
    val from = prefix.last()
    val base = max(from.y, feet.y)
    var lowest: Double? = null

    for (extra in 1..16) {
        val apex = base + extra
        val points = prefix + listOf(AgentVec3(from.x, apex, from.z), AgentVec3(feet.x, apex, feet.z), feet)
        if (Route.plan(this, points, stepLength) != null) {
            lowest = apex
            break
        }
    }
    val apex = lowest ?: return null

    for (candidate in doubleArrayOf(apex + 1.0, apex)) {
        val points = prefix + listOf(AgentVec3(from.x, candidate, from.z), AgentVec3(feet.x, candidate, feet.z), feet)
        planDetour(points, stepLength)?.let { return it }
    }
    return null
}

internal fun Terrain.repairRoute(route: Route, stepLength: Double): Route {
    for (step in doubleArrayOf(stepLength, min(stepLength, 3.0), 2.0)) {
        val repaired = planDetour(route.points, step) ?: continue
        if (firstBlockedStep(repaired) == null) return repaired
    }
    return route
}
private fun Terrain.firstBlockedStep(route: Route): Int? {
    var previous = route.start
    for ((index, step) in route.steps.withIndex()) {
        if (!isLineClear(previous, step.position)) return index
        previous = step.position
    }
    return null
}

private fun Terrain.isLineClear(from: AgentVec3, to: AgentVec3): Boolean {
    val count = max(1, ceil(from.distanceTo(to) / 0.25).toInt())
    for (sample in 1 until count) {
        if (!isClear(box(from.lerp(to, sample.toDouble() / count)))) return false
    }
    return true
}
