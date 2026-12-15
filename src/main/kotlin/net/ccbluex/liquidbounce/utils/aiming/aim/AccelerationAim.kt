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
import net.minecraft.util.Mth
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.math.withSign

class AccelerationAim(parent: ModeValueGroup<*>, hasPoint: Boolean = false) : SpeedAim(
    "Acceleration",
    parent,
    emptyList(),
    hasPoint,
    { direction ->
        val maxSpeed by floatRange("${direction}MaxSpeed", 180f..180f, 0f..180f, "°/tick")
        val acceleration by floatRange(
            "${direction}Acceleration", 20f..25f, 1f..180f, "°/tick²",
            if (direction == "Horizontal") listOf("YawAcceleration") else listOf("PitchAcceleration"),
        )
        Limits { isSlowest ->
            val speed = if (isSlowest) maxSpeed.start else maxSpeed.random()
            val thrust = if (isSlowest) acceleration.start else acceleration.random()
            Pace { rest, length, _, velocity ->
                val wanted = along(rest, length, speed)
                val braked = min(abs(wanted), sqrt(2f * thrust * abs(rest))).withSign(wanted)
                val step = Mth.approach(velocity, braked, thrust)
                if (step * rest > 0f && abs(step) > abs(rest)) rest else step
            }
        }
    },
)
