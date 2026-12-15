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
package net.ccbluex.liquidbounce.utils.aiming.aim

import net.ccbluex.liquidbounce.config.types.group.Mode
import net.ccbluex.liquidbounce.config.types.group.ModeValueGroup
import net.ccbluex.liquidbounce.features.addon.AddonApi
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.aiming.data.RotationDelta
import net.ccbluex.liquidbounce.utils.aiming.point.PointInsideBox
import net.minecraft.world.entity.Entity
import net.minecraft.world.phys.Vec3

@AddonApi
abstract class Aim(
    name: String,
    override val parent: ModeValueGroup<*>,
    aliases: List<String> = emptyList(),
) : Mode(name, aliases) {

    abstract fun turn(view: Rotation, goal: AimGoal, isFresh: Boolean): RotationDelta

    abstract fun ticksToReach(from: Rotation, goal: AimGoal): Int

    open fun shouldTurn(isDue: (ticks: Int) -> Boolean, ticks: Int): Boolean = true

    open fun adjust(point: PointInsideBox, eyes: Vec3, isExempt: (Vec3) -> Boolean): PointInsideBox = point

}

@AddonApi
class AimGoal @JvmOverloads constructor(
    val rotation: Rotation,
    val width: Float,
    val height: Float,
    val isReached: Boolean,
    val kind: Kind = Kind.BLOCK,
    val distance: Float = 0f,
    val entity: Entity? = null,
) {

    @AddonApi
    enum class Kind {
        ENTITY,

        BLOCK,

        CAMERA,

        FLICK,
    }

}
