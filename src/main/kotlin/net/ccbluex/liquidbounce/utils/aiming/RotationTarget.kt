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
import net.ccbluex.liquidbounce.utils.aiming.aim.AimGoal
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.aiming.data.Surface
import net.ccbluex.liquidbounce.utils.aiming.features.MovementCorrection
import net.ccbluex.liquidbounce.utils.aiming.features.processors.RotationProcessor
import net.ccbluex.liquidbounce.utils.aiming.utils.RotationUtil
import net.ccbluex.liquidbounce.utils.client.player
import net.ccbluex.liquidbounce.utils.entity.rotation
import net.minecraft.world.entity.Entity
import kotlin.math.abs
import kotlin.math.max

/**
 * An aim plan is a plan to aim at a certain rotation.
 * It is being used to calculate the next rotation to aim at.
 */
@AddonApi
@Suppress("LongParameterList")
class RotationTarget @JvmOverloads constructor(
    val yaw: Float?,
    val pitch: Float?,
    val entity: Entity? = null,
    val aim: RotationProcessor? = null,
    /**
     * The ticks until reset defines the amount of ticks until we are rotating back.
     */
    val ticksUntilReset: Int = 1,
    /**
     * The reset threshold defines the threshold at which we are going to reset the aim plan.
     * The threshold is being calculated by the distance between the current rotation and the rotation we want to aim.
     *
     * TODO: Replace this with a fixed check that checks if our current mouse movement
     *   outperforms the threshold.
     */
    val resetThreshold: Float = 1f,
    /**
     * Consider if the inventory is open or not. If the inventory is open, we might not want to continue updating.
     */
    val considerInventory: Boolean = false,
    val movementCorrection: MovementCorrection = MovementCorrection.SILENT,
    surface: Surface? = null,
    val tolerance: Float = 0f,
) {

    val surface: Surface? = surface ?: entity?.let(Surface::of)

    internal var onGoing: ((going: Rotation) -> Boolean)? = null

    @AddonApi
    val isMetByServer: Boolean
        get() = isMetBy(RotationManager.serverRotation)

    fun rotation(otherwise: Rotation) = Rotation(yaw ?: otherwise.yaw, pitch ?: otherwise.pitch)

    @AddonApi
    fun isMetBy(rotation: Rotation): Boolean {
        surface?.let { return it.isHitBy(player.eyePosition, rotation) }

        val margin = max(tolerance, RotationUtil.gcd.toFloat() / 2)
        val delta = rotation.rotationDeltaTo(rotation(otherwise = rotation))
        return abs(delta.deltaYaw) <= margin && abs(delta.deltaPitch) <= margin
    }

    internal fun going(rotation: Rotation) {
        if (onGoing?.invoke(rotation) == true) {
            onGoing = null
        }
    }

    /**
     * Calculates the next rotation to aim at.
     * [currentRotation] is the current rotation or rather last rotation we aimed at. It is being used to calculate the
     * next rotation.
     */
    fun towards(currentRotation: Rotation, isResetting: Boolean, isFresh: Boolean): Rotation {
        val camera = player.rotation
        val goal = if (isResetting) AimGoal(camera, kind = AimGoal.Kind.CAMERA) else goal(currentRotation, camera)
        val turn = (aim ?: return goal.rotation).turn(currentRotation, goal, isFresh)
        return currentRotation.add(y = turn.deltaYaw, x = turn.deltaPitch)
    }

    private fun goal(view: Rotation, camera: Rotation): AimGoal {
        val rotation = rotation(otherwise = camera)
        val kind = if (entity != null) AimGoal.Kind.ENTITY else AimGoal.Kind.BLOCK
        val eyes = player.eyePosition
        val size = surface?.sizeFrom(eyes)
        return AimGoal(
            rotation,
            width = size?.deltaYaw ?: (tolerance * 2),
            height = size?.deltaPitch ?: (tolerance * 2),
            kind = kind,
            entity = entity,
        ) { isMetBy(view) }
    }

}
