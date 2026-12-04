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

import net.ccbluex.agent.math.AABB as AgentAABB
import net.ccbluex.agent.math.BlockPos
import net.ccbluex.agent.math.Vec3 as AgentVec3
import net.ccbluex.agent.pathfinder.teleport.Route
import net.ccbluex.agent.pathfinder.terrain.Terrain
import net.ccbluex.agent.pathfinder.terrain.reachPositions
import net.ccbluex.agent.v26_3.toMinecraft
import net.ccbluex.liquidbounce.config.types.list.Tagged
import net.ccbluex.liquidbounce.utils.client.player
import net.ccbluex.liquidbounce.utils.raytracing.hasLineOfSight
import net.minecraft.world.entity.LivingEntity
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

internal enum class TpAuraLandingSide(override val tag: String) : Tagged {
    ANY("Any"),
    BEHIND("Behind"),
    FLANKS("Flanks"),
}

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
private val RETREAT_DISTANCES = doubleArrayOf(8.0, 10.0, 12.0, 16.0)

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

internal fun Terrain.retreatPos(from: AgentVec3, home: AgentVec3): AgentVec3? {
    val delta = home.subtract(from).horizontal()
    val forward = if (delta.lengthSqr() > 1.0E-8) delta.normalize() else AgentVec3(0.0, 0.0, 1.0)

    for (distance in RETREAT_DISTANCES) {
        for (step in 0 until 8) {
            val angle = step * (PI * 2.0 / 8)
            val direction = forward.yRot((-angle).toFloat())
            feet(BlockPos.containing(from.add(direction.scale(distance))))?.let { return it }
        }
    }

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

internal fun Terrain.findAttackPositions(
    target: LivingEntity,
    box: AgentAABB,
    from: AgentVec3,
    reachRange: ClosedFloatingPointRange<Double>,
    throughWallRange: Double?,
    landingSide: TpAuraLandingSide,
    requireSupport: Boolean = true,
): List<BlockPos> {
    var radius = reachRange.start
    var visible = reachPositions(box, radius, from, requiresSupport = requireSupport)
    if (visible.isEmpty() && reachRange.endInclusive > radius) {
        radius = reachRange.endInclusive
        visible = reachPositions(box, radius, from, requiresSupport = requireSupport)
    }

    val eyeHeight = player.eyeHeight.toDouble()
    val blind = if (throughWallRange != null) {
        scanPositions(box, throughWallRange, eyeHeight, requireSupport) { _, _ -> true }.sortedWith(
            compareBy(
                { feetOrCenter(it).let { feet -> box.distanceToSqr(feet.add(0.0, eyeHeight, 0.0)) } },
                { feetOrCenter(it).distanceToSqr(from) },
            ),
        )
    } else {
        emptyList()
    }

    val facing = AgentVec3.directionFromRotation(0f, target.yBodyRot)
    val preferred = if (landingSide == TpAuraLandingSide.ANY) {
        emptyList()
    } else {
        val blindRangeSq = throughWallRange?.let { it * it } ?: -1.0
        scanPositions(box, radius, eyeHeight, requireSupport) { feet, eyes ->
            sideTier(feet, box.center, facing, landingSide) == 0 &&
                (hasLineOfSight(eyes.toMinecraft(), target.eyePosition) || box.distanceToSqr(eyes) <= blindRangeSq)
        }
    }

    val all = (preferred + visible + blind).distinct().take(16)
    if (landingSide == TpAuraLandingSide.ANY) return all

    val center = box.center
    return all.sortedWith(
        compareBy(
            { sideTier(feetOrCenter(it), center, facing, landingSide) },
            { feetOrCenter(it).distanceToSqr(center) },
        ),
    )
}

private inline fun Terrain.scanPositions(
    box: AgentAABB,
    radius: Double,
    eyeHeight: Double,
    requireSupport: Boolean,
    accept: (feet: AgentVec3, eyes: AgentVec3) -> Boolean,
): List<BlockPos> {
    val center = BlockPos.containing(box.center)
    val r = ceil(radius).toInt()
    val radiusSq = radius * radius
    val positions = ArrayList<BlockPos>()

    for (dx in -r..r) {
        for (dz in -r..r) {
            for (dy in -r - 2..r) {
                val pos = center.offset(dx, dy, dz)
                val feet = feetAt(pos, requireSupport) ?: continue
                val eyes = feet.add(0.0, eyeHeight, 0.0)
                if (!box(feet).intersects(box) && box.distanceToSqr(eyes) <= radiusSq && accept(feet, eyes)) {
                    positions += pos
                }
            }
        }
    }
    return positions
}

private fun sideTier(feet: AgentVec3, center: AgentVec3, facing: AgentVec3, side: TpAuraLandingSide): Int {
    if (side == TpAuraLandingSide.ANY) return 0
    val toFeet = AgentVec3(feet.x - center.x, 0.0, feet.z - center.z)
    if (toFeet.lengthSqr() < 1.0E-6) return 1

    val dot = toFeet.normalize().dot(facing)
    return when (side) {
        TpAuraLandingSide.BEHIND -> when {
            dot < -0.5 -> 0
            dot > 0.5 -> 2
            else -> 1
        }
        TpAuraLandingSide.FLANKS -> when {
            dot < -0.5 -> 1
            dot > 0.5 -> 2
            else -> 0
        }
        TpAuraLandingSide.ANY -> 0
    }
}
