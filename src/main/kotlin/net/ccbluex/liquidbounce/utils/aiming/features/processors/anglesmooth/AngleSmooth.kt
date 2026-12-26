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
package net.ccbluex.liquidbounce.utils.aiming.features.processors.anglesmooth

import net.ccbluex.liquidbounce.config.types.group.ModeValueGroup
import net.ccbluex.liquidbounce.utils.aiming.aim.Aim
import net.ccbluex.liquidbounce.utils.aiming.aim.AimGoal
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.aiming.data.RotationDelta

/**
 * An [AngleSmooth]'er, but as choice
 */
abstract class AngleSmooth(
    name: String,
    parent: ModeValueGroup<*>,
    aliases: List<String> = emptyList()
) : Aim(name, parent, aliases) {

    abstract fun process(
        goal: AimGoal,
        currentRotation: Rotation,
        targetRotation: Rotation
    ): Rotation

    abstract fun calculateTicks(
        currentRotation: Rotation,
        targetRotation: Rotation
    ): Int

    override fun turn(view: Rotation, goal: AimGoal, isFresh: Boolean): RotationDelta =
        view.rotationDeltaTo(process(goal, view, goal.rotation))

    override fun ticksToReach(from: Rotation, goal: AimGoal): Int =
        calculateTicks(from, goal.rotation)

}
