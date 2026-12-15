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
import net.ccbluex.liquidbounce.utils.aiming.aim.PacketAim
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.aiming.data.Surface
import net.ccbluex.liquidbounce.utils.aiming.features.MovementCorrection
import net.ccbluex.liquidbounce.utils.aiming.features.processors.anglesmooth.impl.AccelerationAngleSmooth
import net.ccbluex.liquidbounce.utils.aiming.features.processors.anglesmooth.impl.AiAngleSmooth
import net.ccbluex.liquidbounce.utils.aiming.features.processors.anglesmooth.impl.InterpolationAngleSmooth
import net.ccbluex.liquidbounce.utils.aiming.features.processors.anglesmooth.impl.LinearAngleSmooth
import net.ccbluex.liquidbounce.utils.aiming.features.processors.anglesmooth.impl.SigmoidAngleSmooth
import net.ccbluex.liquidbounce.utils.aiming.point.PointTracker
import net.minecraft.world.entity.Entity
import net.minecraft.world.phys.Vec3

@AddonApi
open class RotationsValueGroup(
    owner: EventListener,
    movementCorrection: MovementCorrection = MovementCorrection.SILENT,
    isTimed: Boolean = false,
    hasPoint: Boolean = false,
    isCombat: Boolean = hasPoint,
) : ValueGroup("Rotations") {

    private val aim = modes<Aim>(owner, "Aim", listOf("AngleSmooth"), { 0 }) {
        val linear = LinearAngleSmooth(it)
        buildList {
            add(linear)
            add(SigmoidAngleSmooth(it))
            add(InterpolationAngleSmooth(it))
            add(AccelerationAngleSmooth(it))
            if (isCombat) {
                add(AiAngleSmooth(it, linear))
            }
            if (isTimed) {
                add(PacketAim(it))
            }
        }.toTypedArray()
    }

    private val movementCorrection by enumChoice("MovementCorrection", movementCorrection)
    private val point = if (hasPoint) PointTracker(owner, this, aim) else null

    val isPacket
        get() = aim.activeMode is PacketAim

    fun findPoint(eyes: Vec3, entity: Entity, ticks: Int = 0) =
        checkNotNull(point) { "These rotations aim at no entity" }.findPoint(eyes, entity, ticks)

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
        eyes: (() -> Vec3)? = null,
    ) = toRotationTarget(
        rotation.yaw, rotation.pitch, entity, considerInventory, surface, tolerance, isRehearsed, isDue, eyes,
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
        isRehearsed: Boolean = false,
        isDue: ((ticks: Int) -> Boolean)? = null,
        eyes: (() -> Vec3)? = null,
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
        eyes,
    )

    fun calculateTicks(
        rotation: Rotation,
        kind: AimGoal.Kind = AimGoal.Kind.BLOCK,
        from: Rotation = RotationManager.actualServerRotation,
        size: Float = 0f,
    ) = aim.activeMode.ticksToReach(from, AimGoal(rotation, size, size, false, kind))

    fun calculateTicks(target: RotationTarget): Int {
        val from = RotationManager.actualServerRotation
        return target.aim?.ticksToReach(from, aimGoalFor(from, target)) ?: 0
    }

}
