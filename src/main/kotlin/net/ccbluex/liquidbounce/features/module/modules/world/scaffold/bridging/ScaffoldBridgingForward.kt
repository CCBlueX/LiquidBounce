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
package net.ccbluex.liquidbounce.features.module.modules.world.scaffold.bridging

import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.ModuleScaffold
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.block.targetfinding.BlockPlacementTarget
import net.ccbluex.liquidbounce.utils.math.geometry.Line
import net.minecraft.world.phys.Vec3

object ScaffoldBridgingForward : ScaffoldBridging("Forward", listOf("Expand")) {

    private val length by int("Length", 4, 1..10, "blocks")

    override val isExpanding: Boolean
        get() = isSelected && !ModuleScaffold.isTowering

    override val throughWalls: Boolean
        get() = true

    override val aimsAtBlockBox: Boolean
        get() = true

    override fun candidatePositions(start: Vec3, line: Line?): List<Vec3> {
        if (!isExpanding) {
            return listOf(start)
        }
        val step = line?.direction ?: Vec3.directionFromRotation(0f, player.yRot)
        return List(length) { start.add(step.scale(it.toDouble())) }
    }

    override fun rotationFor(target: BlockPlacementTarget): Rotation =
        Rotation.lookingAt(Vec3.atCenterOf(target.placedBlock), player.eyePosition)

}
