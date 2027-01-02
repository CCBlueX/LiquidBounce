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

import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.aiming.data.RotationDelta
import net.minecraft.world.phys.Vec3

internal class Sight(
    val goal: AimGoal,
    val moved: RotationDelta = NO_TURN,
    val passed: RotationDelta = NO_TURN,
    val ahead: List<RotationDelta> = emptyList(),
)

internal class Trail {

    private var ticks = 0
    private var lastPoint: Vec3? = null
    private var lastEyes: Vec3? = null

    fun sight(goal: AimGoal, point: Vec3, eyes: Vec3, nextEyes: List<Vec3>): Sight? {
        val rotation = Rotation.lookingAt(point, eyes)
        val moved = Rotation.lookingAt(lastPoint ?: point, eyes).rotationDeltaTo(rotation)
        val passed = Rotation.lookingAt(point, lastEyes ?: eyes).rotationDeltaTo(rotation)
        val ahead = nextEyes.map { next -> rotation.rotationDeltaTo(Rotation.lookingAt(point, next)) }
        lastPoint = point
        lastEyes = eyes
        return Sight(AimGoal(rotation, goal.width, goal.height), moved, passed, ahead).takeIf { ++ticks > 2 }
    }

}
