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

import net.ccbluex.liquidbounce.config.types.CurveValue.Axis.Companion.axis
import net.ccbluex.liquidbounce.config.types.group.ModeValueGroup
import net.ccbluex.liquidbounce.utils.kotlin.random
import org.joml.Vector2f

class CurveAim(parent: ModeValueGroup<*>, hasPoint: Boolean = false) : SpeedAim(
    "Curve",
    parent,
    emptyList(),
    hasPoint,
    { direction ->
        val maxSpeed by floatRange("${direction}MaxSpeed", 180f..180f, 0f..180f, "°/tick")
        val speedCurve = curve(
            "${direction}SpeedCurve",
            mutableListOf(Vector2f(0f, 100f), Vector2f(100f, 100f)),
            xAxis = "Turn progress (%)" axis 0f..100f,
            yAxis = "Share of max speed (%)" axis 5f..100f,
        )
        Limits { isSlowest ->
            val speed = if (isSlowest) maxSpeed.start else maxSpeed.random()
            Pace { rest, length, progress, _ ->
                along(rest, length, speed * speedCurve.transform(progress * 100f) / 100f)
            }
        }
    },
)
