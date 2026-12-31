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
import net.ccbluex.agent.pathfinder.terrain.Terrain
import net.ccbluex.agent.pathfinder.terrain.reachPositions
import net.ccbluex.liquidbounce.config.types.list.Tagged
import net.ccbluex.liquidbounce.utils.client.player
import net.minecraft.world.entity.LivingEntity
import java.util.Comparator.comparingDouble
import java.util.Comparator.comparingInt
import kotlin.math.ceil

internal enum class TpAuraLandingSide(override val tag: String) : Tagged {
    ANY("Any"),
    BEHIND("Behind"),
    FLANKS("Flanks"),
}

internal fun Terrain.findAttackPositions(
    target: LivingEntity,
    box: AgentAABB,
    from: AgentVec3,
    reachRange: ClosedFloatingPointRange<Double>,
    throughWallRange: Double?,
    landingSide: TpAuraLandingSide,
    requireSupport: Boolean = true,
    accept: (AgentVec3) -> Boolean = { true },
): List<BlockPos> {
    var radius = reachRange.start
    var visible = visiblePositions(box, radius, from, requireSupport, accept)
    if (visible.isEmpty() && reachRange.endInclusive > radius) {
        radius = reachRange.endInclusive
        visible = visiblePositions(box, radius, from, requireSupport, accept)
    }

    val eyeHeight = player.eyeHeight.toDouble()
    val blind = if (throughWallRange != null) {
        scanPositions(box, throughWallRange, eyeHeight, requireSupport) { feet, _ ->
            accept(feet)
        }.sortedWith(
            comparingDouble<BlockPos> { feetOrCenter(it).let { feet ->
                box.distanceToSqr(feet.add(0.0, eyeHeight, 0.0))
            } }
                .thenComparingDouble { feetOrCenter(it).distanceToSqr(from) }
        )
    } else {
        emptyList()
    }

    val facing = AgentVec3.directionFromRotation(0f, target.yBodyRot)
    val center = box.center
    val rank = comparingInt<BlockPos> { sideTier(feetOrCenter(it), center, facing, landingSide) }
        .thenComparingDouble { feetOrCenter(it).distanceToSqr(center) }
    val preferred = if (landingSide == TpAuraLandingSide.ANY) {
        emptyList()
    } else {
        scanPositions(box, radius, eyeHeight, requireSupport) { feet, _ ->
            sideTier(feet, center, facing, landingSide) == 0 && accept(feet)
        }.sortedWith(rank).take(16)
    }

    val all = buildSet {
        addAll(preferred)
        addAll(visible)
        addAll(blind)
    }
    return if (landingSide == TpAuraLandingSide.ANY) all.take(16) else all.sortedWith(rank).take(16)
}

private fun Terrain.visiblePositions(
    box: AgentAABB,
    radius: Double,
    from: AgentVec3,
    requireSupport: Boolean,
    accept: (AgentVec3) -> Boolean,
): List<BlockPos> = reachPositions(box, radius, from, requiresSupport = requireSupport)
    .filter { pos -> feetAt(pos, requireSupport)?.let(accept) == true }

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
    }
}
