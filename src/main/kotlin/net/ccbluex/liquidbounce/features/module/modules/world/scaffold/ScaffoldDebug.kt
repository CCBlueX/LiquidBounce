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
package net.ccbluex.liquidbounce.features.module.modules.world.scaffold

import net.ccbluex.liquidbounce.features.module.modules.render.debug.DebuggedBox
import net.ccbluex.liquidbounce.features.module.modules.render.debug.DebuggedPoint
import net.ccbluex.liquidbounce.features.module.modules.render.debug.debugGeometry
import net.ccbluex.liquidbounce.features.module.modules.render.debug.debugParameter
import net.ccbluex.liquidbounce.render.engine.type.Color4b
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.block.targetfinding.BlockPlacementTarget
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3

internal inline fun ModuleScaffold.debugTarget(target: BlockPlacementTarget?, aim: Rotation?, spot: () -> Vec3?) {
    debugParameter("Target") {
        target?.let { "${it.placedBlock.toShortString()}, ${it.direction} face" } ?: "None"
    }
    debugParameter("Aim") { aim?.let { "%.1f / %.1f".format(it.yaw, it.pitch) } ?: "None" }
    debugGeometry("Target") { target?.let { DebuggedBox(AABB(it.placedBlock), Color4b.GREEN.with(a = 60)) } }
    debugGeometry("Face") {
        target?.let {
            val normal = it.direction.unitVec3
            val face = AABB(it.interactedBlockPos).contract(-normal.x * 0.98, -normal.y * 0.98, -normal.z * 0.98)
            DebuggedBox(face, Color4b.RED.with(a = 120))
        }
    }
    debugGeometry("AimSpot") { spot()?.let { DebuggedPoint(it, Color4b.BLUE, size = 0.08) } }
}
