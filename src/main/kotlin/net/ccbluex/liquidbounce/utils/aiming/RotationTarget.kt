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
package net.ccbluex.liquidbounce.utils.aiming

import net.ccbluex.liquidbounce.features.addon.AddonApi
import net.ccbluex.liquidbounce.utils.aiming.aim.Aim
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.aiming.data.Surface
import net.ccbluex.liquidbounce.utils.aiming.features.MovementCorrection
import net.ccbluex.liquidbounce.utils.aiming.utils.RotationUtil
import net.ccbluex.liquidbounce.utils.aiming.utils.RotationUtil.angleDifference
import net.ccbluex.liquidbounce.utils.client.player
import net.minecraft.world.entity.Entity
import net.minecraft.world.phys.Vec3
import kotlin.math.abs
import kotlin.math.max

@AddonApi
@Suppress("LongParameterList")
class RotationTarget @JvmOverloads constructor(
    val yaw: Float?,
    val pitch: Float?,
    val entity: Entity? = null,
    val aim: Aim? = null,
    val considerInventory: Boolean = false,
    val movementCorrection: MovementCorrection = MovementCorrection.SILENT,
    val surface: Surface? = null,
    val tolerance: Float = 0f,
    val isRehearsed: Boolean = false,
    val isDue: ((ticks: Int) -> Boolean)? = null,
    val eyes: (() -> Vec3)? = null,
) {

    init {
        require(yaw != null || pitch != null) { "A rotation target has to turn at least one axis" }
    }

    @JvmOverloads
    constructor(
        rotation: Rotation,
        entity: Entity? = null,
        aim: Aim? = null,
        considerInventory: Boolean = false,
        movementCorrection: MovementCorrection = MovementCorrection.SILENT,
        surface: Surface? = null,
        tolerance: Float = 0f,
        isRehearsed: Boolean = false,
        isDue: ((ticks: Int) -> Boolean)? = null,
        eyes: (() -> Vec3)? = null,
    ) : this(
        rotation.yaw,
        rotation.pitch,
        entity,
        aim,
        considerInventory,
        movementCorrection,
        surface,
        tolerance,
        isRehearsed,
        isDue,
        eyes,
    )

    val eyePosition: Vec3
        get() = eyes?.invoke() ?: player.eyePosition

    val hitSurface: Surface?
        get() = surface ?: entity?.let(Surface::of)

    fun rotation(otherwise: Rotation) = Rotation(yaw ?: otherwise.yaw, pitch ?: otherwise.pitch)

}

internal fun RotationTarget.isMetBy(rotation: Rotation): Boolean {
    hitSurface?.let { surface ->
        return surface.isHitBy(eyePosition, rotation)
    }

    val margin = max(tolerance, RotationUtil.gcd.toFloat() / 2)
    val yaw = yaw
    val pitch = pitch
    return (yaw == null || abs(angleDifference(rotation.yaw, yaw)) <= margin) &&
        (pitch == null || abs(rotation.pitch - pitch) <= margin)
}
