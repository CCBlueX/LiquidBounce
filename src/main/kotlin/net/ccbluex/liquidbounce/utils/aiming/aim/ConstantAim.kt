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
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with LiquidBounce. If not, see <https://www.gnu.org/licenses/>.
 */
package net.ccbluex.liquidbounce.utils.aiming.aim

import net.ccbluex.liquidbounce.config.types.group.ModeValueGroup
import net.ccbluex.liquidbounce.utils.kotlin.random

class ConstantAim(parent: ModeValueGroup<*>, hasPoint: Boolean = false) : SpeedAim(
    "Constant",
    parent,
    listOf("Linear", "Custom"),
    hasPoint,
    { direction ->
        val turnSpeed by floatRange(
            "${direction}TurnSpeed", 180f..180f, 0f..180f, "°/tick", listOf("${direction}MaxSpeed"),
        )
        Limits { isSlowest ->
            val speed = if (isSlowest) turnSpeed.start else turnSpeed.random()
            Pace { rest, length, _, _ -> along(rest, length, speed) }
        }
    },
)
