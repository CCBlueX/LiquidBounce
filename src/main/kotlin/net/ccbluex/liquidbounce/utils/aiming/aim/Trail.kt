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
import net.ccbluex.liquidbounce.utils.math.fma
import net.minecraft.world.phys.Vec3

internal class Sight(val goal: AimGoal, val moved: RotationDelta = NO_TURN, val passed: RotationDelta = NO_TURN)

internal class Trail {

    private val points = ArrayDeque<Vec3>()
    private var lastEyes: Vec3? = null

    fun sight(goal: AimGoal, distance: Double, eyes: Vec3): Sight? {
        val eyesBefore = lastEyes ?: eyes
        lastEyes = eyes
        points.addLast(eyes.fma(distance, goal.rotation.directionVector))
        if (points.size < 3) {
            return null
        }

        val seen = points[points.size - 3]
        val seenBefore = if (points.size > 3) points.removeFirst() else seen
        val rotation = Rotation.lookingAt(seen, eyes)
        return Sight(
            AimGoal(rotation, goal.width, goal.height),
            moved = Rotation.lookingAt(seenBefore, eyes).rotationDeltaTo(rotation),
            passed = Rotation.lookingAt(seen, eyesBefore).rotationDeltaTo(rotation),
        )
    }

}
