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
import net.ccbluex.liquidbounce.utils.math.geometry.Line
import net.minecraft.world.phys.Vec3

object ScaffoldBridgingForward : ScaffoldBridging("Forward", listOf("Expand")) {

    private val length by int("Length", 4, 1..10, "blocks")

    val isExpanding
        get() = isSelected && !ModuleScaffold.isTowering

    fun positions(from: Vec3, line: Line?): List<Vec3> {
        if (!isExpanding) {
            return listOf(from)
        }
        val step = line?.direction ?: Vec3.directionFromRotation(0f, player.yRot)
        return List(length) { from.add(step.scale(it.toDouble())) }
    }

}
