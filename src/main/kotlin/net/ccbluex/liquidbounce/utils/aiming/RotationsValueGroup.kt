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

import net.ccbluex.liquidbounce.config.types.group.ValueGroup
import net.ccbluex.liquidbounce.event.EventListener
import net.ccbluex.liquidbounce.features.addon.AddonApi
import net.ccbluex.liquidbounce.utils.aiming.aim.Aim
import net.ccbluex.liquidbounce.utils.aiming.aim.AimGoal
import net.ccbluex.liquidbounce.utils.aiming.aim.HumanAim
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.aiming.data.Surface
import net.ccbluex.liquidbounce.utils.aiming.features.MovementCorrection
import net.ccbluex.liquidbounce.utils.aiming.features.processors.anglesmooth.impl.AccelerationAngleSmooth
import net.ccbluex.liquidbounce.utils.aiming.features.processors.anglesmooth.impl.AiAngleSmooth
import net.ccbluex.liquidbounce.utils.aiming.features.processors.anglesmooth.impl.InterpolationAngleSmooth
import net.ccbluex.liquidbounce.utils.aiming.features.processors.anglesmooth.impl.LinearAngleSmooth
import net.ccbluex.liquidbounce.utils.aiming.features.processors.anglesmooth.impl.SigmoidAngleSmooth
import net.ccbluex.liquidbounce.utils.client.player
import net.ccbluex.liquidbounce.utils.entity.rotation
import net.ccbluex.liquidbounce.utils.kotlin.Priority
import net.minecraft.world.entity.Entity
import kotlin.math.max

/**
 * Configurable to configure the dynamic rotation engine
 */
@AddonApi
open class RotationsValueGroup(
    private val owner: EventListener,
    movementCorrection: MovementCorrection = MovementCorrection.SILENT,
    combatSpecific: Boolean = false
) : ValueGroup("Rotations") {

    internal val angleSmooth = modes<Aim>(owner, "AngleSmooth", 0) {
        val linearAngleSmooth = LinearAngleSmooth(it)
        val interpolationAngleSmooth = if (combatSpecific) InterpolationAngleSmooth(it) else null

        listOfNotNull(
            linearAngleSmooth,
            SigmoidAngleSmooth(it),
            interpolationAngleSmooth,
            AccelerationAngleSmooth(it),
            HumanAim(it),
            if (combatSpecific) AiAngleSmooth(it, interpolationAngleSmooth ?: linearAngleSmooth) else null
        ).toTypedArray()
    }

    internal val aim
        get() = angleSmooth.activeMode

    private val movementCorrection by enumChoice("MovementCorrection", movementCorrection)
    private val resetThreshold by float("ResetThreshold", 2f, 1f..180f)
    private val ticksUntilReset by int("TicksUntilReset", 5, 1..30, "ticks")

    @AddonApi
    @JvmOverloads
    fun toRotationTarget(
        rotation: Rotation,
        entity: Entity? = null,
        considerInventory: Boolean = false,
        surface: Surface? = null,
        tolerance: Float = 0f,
    ) = toRotationTarget(
        rotation.yaw,
        rotation.pitch,
        entity,
        considerInventory = considerInventory,
        surface = surface,
        tolerance = tolerance,
    )

    @AddonApi
    @Suppress("LongParameterList")
    fun toRotationTarget(
        yaw: Float? = null,
        pitch: Float? = null,
        entity: Entity? = null,
        considerInventory: Boolean = false,
        surface: Surface? = null,
        tolerance: Float = 0f,
    ) = RotationTarget(
        yaw,
        pitch,
        entity,
        aim,
        ticksUntilReset,
        resetThreshold,
        considerInventory,
        movementCorrection,
        surface,
        tolerance,
    )

    @AddonApi
    @JvmOverloads
    fun rotateTo(
        rotation: Rotation,
        priority: Priority,
        entity: Entity? = null,
        considerInventory: Boolean = false,
        surface: Surface? = null,
        tolerance: Float = 0f,
        onGoing: ((going: Rotation) -> Boolean)? = null,
    ) = toRotationTarget(rotation, entity, considerInventory, surface, tolerance)
        .also { RotationManager.setRotationTarget(it, priority, owner, onGoing) }

    @AddonApi
    fun rotateTo(
        yaw: Float? = null,
        pitch: Float? = null,
        priority: Priority,
        considerInventory: Boolean = false,
        tolerance: Float = 0f,
    ) = toRotationTarget(yaw, pitch, considerInventory = considerInventory, tolerance = tolerance)
        .also { RotationManager.setRotationTarget(it, priority, owner) }

    /**
     * How long it takes to rotate to a rotation in ticks
     *
     * Calculates the difference from the server rotation to the target rotation and divides it by the
     * minimum turn speed (to make sure we are always there in time)
     *
     * @param rotation The rotation to rotate to
     * @return The amount of ticks it takes to rotate to the rotation
     */
    fun calculateTicks(rotation: Rotation) = aim
        .ticksToReach(RotationManager.actualServerRotation, AimGoal(rotation))

    internal fun ticksToHold(rotation: Rotation) =
        max(calculateTicks(rotation), aim.ticksToReach(player.rotation, AimGoal(rotation)))

}
