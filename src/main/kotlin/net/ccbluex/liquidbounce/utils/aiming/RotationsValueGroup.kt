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
import net.ccbluex.liquidbounce.utils.aiming.aim.ConstantAim
import net.ccbluex.liquidbounce.utils.aiming.aim.FlickAim
import net.ccbluex.liquidbounce.utils.aiming.aim.HumanAiAim
import net.ccbluex.liquidbounce.utils.aiming.aim.HumanAim
import net.ccbluex.liquidbounce.utils.aiming.aim.PacketAim
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.aiming.data.Surface
import net.ccbluex.liquidbounce.utils.aiming.features.MovementCorrection
import net.ccbluex.liquidbounce.utils.aiming.point.PointTracker
import net.minecraft.world.entity.Entity
import net.minecraft.world.phys.Vec3

/**
 * The rotation settings of a module.
 */
@AddonApi
open class RotationsValueGroup(
    owner: EventListener,
    movementCorrection: MovementCorrection = MovementCorrection.SILENT,
    isTimed: Boolean = false,
    hasPoint: Boolean = false,
) : ValueGroup("Rotations") {

    private val aim = modes<Aim>(owner, "Aim", listOf("AngleSmooth"), { 0 }) {
        val human = HumanAim(it)
        if (isTimed) {
            arrayOf(ConstantAim(it, hasPoint), human, HumanAiAim(it, human), FlickAim(it), PacketAim(it))
        } else {
            arrayOf(ConstantAim(it, hasPoint), human, HumanAiAim(it, human))
        }
    }

    private val movementCorrection by enumChoice("MovementCorrection", movementCorrection)
    private val point = if (hasPoint) PointTracker(owner, this, aim) else null

    val isPacket
        get() = aim.activeMode is PacketAim

    fun findPoint(eyes: Vec3, entity: Entity, ticks: Int = 0) =
        checkNotNull(point) { "These rotations aim at no entity" }.findPoint(eyes, entity, ticks)

    /**
     * A target on both axes, with these settings.
     */
    @AddonApi
    @JvmOverloads
    @Suppress("LongParameterList")
    fun toRotationTarget(
        rotation: Rotation,
        entity: Entity? = null,
        considerInventory: Boolean = false,
        surface: Surface? = null,
        tolerance: Float = 0f,
        isRehearsed: Boolean = false,
        isDue: ((ticks: Int) -> Boolean)? = null,
    ) = toRotationTarget(
        rotation.yaw, rotation.pitch, entity, considerInventory, surface, tolerance, isRehearsed, isDue,
    )

    /**
     * A target with these settings; leave out the axis the module does not care about.
     */
    @AddonApi
    @Suppress("LongParameterList")
    fun toRotationTarget(
        yaw: Float? = null,
        pitch: Float? = null,
        entity: Entity? = null,
        considerInventory: Boolean = false,
        surface: Surface? = null,
        tolerance: Float = 0f,
        isRehearsed: Boolean = false,
        isDue: ((ticks: Int) -> Boolean)? = null,
    ) = RotationTarget(
        yaw,
        pitch,
        entity,
        aim.activeMode,
        considerInventory,
        movementCorrection,
        surface,
        tolerance,
        isRehearsed,
        isDue,
    )

    /**
     * Ticks it takes about to turn from [from], by default the rotation the server has, to [rotation], a goal of
     * [kind] [size] degrees across.
     */
    fun calculateTicks(
        rotation: Rotation,
        kind: AimGoal.Kind = AimGoal.Kind.BLOCK,
        from: Rotation = RotationManager.actualServerRotation,
        size: Float = 0f,
    ) = aim.activeMode.ticksToReach(from, AimGoal(rotation, size, size, false, kind))

    /** Ticks it takes about to turn from the rotation the server has onto [target], as large as it is. */
    fun calculateTicks(target: RotationTarget): Int {
        val from = RotationManager.actualServerRotation
        return target.aim?.ticksToReach(from, RotationManager.aimGoal(from, target)) ?: 0
    }

}
