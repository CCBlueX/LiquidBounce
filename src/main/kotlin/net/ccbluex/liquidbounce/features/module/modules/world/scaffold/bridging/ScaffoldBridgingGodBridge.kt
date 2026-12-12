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

import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.math.geometry.Line
import net.ccbluex.liquidbounce.utils.math.toRadians
import net.minecraft.world.phys.Vec3
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sign
import kotlin.math.sin

object ScaffoldBridgingGodBridge : ScaffoldBridging("GodBridge", listOf("Ninja")) {

    private var side = 1f

    override val shouldHoldLook: Boolean
        get() = true

    fun reset() {
        side = 1f
    }

    override fun look(): Rotation? {
        val movement = movement() ?: return null
        val pitch = 75.5f
        if (movement % 90f != 0f) {
            return Rotation(movement + 180f, pitch)
        }

        val radians = movement.toDouble().toRadians()
        val right = -(player.x - floor(player.x) - 0.5) * cos(radians) -
            (player.z - floor(player.z) - 0.5) * sin(radians)
        if (player.onGround() && abs(right) > 0.15) {
            side = sign(right).toFloat()
        }
        return Rotation(movement + 180f + side * 45f, pitch)
    }

    override fun wantedLine(row: Line): Line {
        val movement = movement()?.takeIf { it % 90f == 0f } ?: return row
        val radians = movement.toDouble().toRadians()
        val offset = side * 0.25
        val start = row.position
        val beside = if (abs(cos(radians)) < 0.5) {
            Vec3(start.x, start.y, floor(start.z) + 0.5 - sin(radians) * offset)
        } else {
            Vec3(floor(start.x) + 0.5 - cos(radians) * offset, start.y, start.z)
        }
        return Line(beside, row.direction)
    }

}
