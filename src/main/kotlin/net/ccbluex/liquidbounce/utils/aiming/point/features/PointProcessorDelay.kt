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

package net.ccbluex.liquidbounce.utils.aiming.point.features

import net.ccbluex.liquidbounce.config.types.group.ValueGroup
import net.ccbluex.liquidbounce.utils.aiming.point.PointInsideBox
import net.minecraft.world.phys.Vec3

/**
 * Lazy Point allows you to set a threshold when the point is going to be updated.
 * If the new point is below this threshold, we return the current point instead
 */
internal class PointProcessorDelay(parent: ValueGroup) : PointProcessor {

    private val delay by parent.intRange("Delay", 0..0, 0..5, "ticks")

    private var ticksLeft = 0
    private var held: PointInsideBox? = null

    override fun process(point: PointInsideBox, eyes: Vec3): PointInsideBox {
        val held = held
        if (held == null || held == point || ticksLeft-- <= 0) {
            this.held = point
            ticksLeft = delay.random()
            return point
        }
        return held
    }

}
