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

import net.ccbluex.liquidbounce.config.types.group.ToggleableValueGroup
import net.ccbluex.liquidbounce.event.EventListener
import net.ccbluex.liquidbounce.utils.aiming.RotationManager
import net.ccbluex.liquidbounce.utils.aiming.point.PointInsideBox
import net.ccbluex.liquidbounce.utils.client.player
import net.ccbluex.liquidbounce.utils.entity.rotation
import net.ccbluex.liquidbounce.utils.math.horizontalDistanceTo
import net.ccbluex.liquidbounce.utils.math.toRadians
import net.minecraft.world.phys.Vec3
import kotlin.math.tan

internal class PointProcessorHeight(parent: EventListener) :
    ToggleableValueGroup(parent, "KeepHeight", true), PointProcessor {

    private val pitch by floatRange("Pitch", 0f..10f, -90f..90f, "°")
    private val margin by float("Margin", 0.05f, 0f..0.5f)

    override fun process(point: PointInsideBox, eyes: Vec3) = point.atViewHeight(eyes, pitch, margin)

}

internal fun PointInsideBox.atViewHeight(
    eyes: Vec3,
    pitch: ClosedFloatingPointRange<Float> = 0f..10f,
    margin: Float = 0.05f,
): PointInsideBox {
    val view = RotationManager.currentRotation ?: player.rotation
    val inset = (box.maxY - box.minY) * margin
    val distance = pos.horizontalDistanceTo(eyes)
    val kept = view.pitch.coerceIn(pitch.start, pitch.endInclusive)
    val height = eyes.y - tan(kept.toDouble().toRadians()) * distance
    return PointInsideBox(Vec3(x(), height.coerceIn(box.minY + inset, box.maxY - inset), z()), box)
}
