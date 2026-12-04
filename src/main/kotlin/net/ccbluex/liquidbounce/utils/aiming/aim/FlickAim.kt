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

import net.ccbluex.liquidbounce.config.types.group.ModeValueGroup
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.aiming.data.RotationDelta
import net.ccbluex.liquidbounce.utils.aiming.point.PointInsideBox
import net.ccbluex.liquidbounce.utils.aiming.point.features.atViewHeight
import net.ccbluex.liquidbounce.utils.aiming.utils.RotationUtil
import net.minecraft.world.phys.Vec3
import java.util.Random
import kotlin.math.abs
import kotlin.math.max

class FlickAim(parent: ModeValueGroup<*>) : Aim("Flick", parent) {

    private val speed by float("Speed", 1f, 0.3f..3f, "x")

    private val hand = Hand(Random())
    private var kind = AimGoal.Kind.FLICK

    override fun turn(view: Rotation, goal: AimGoal, isFresh: Boolean): RotationDelta {
        hand.speed = speed
        val kind = flickOr(goal.kind)
        if (isFresh || kind != this.kind) {
            hand.reset(kind)
        }
        this.kind = kind

        return hand.step(
            view.yaw,
            view.pitch,
            goal.rotation.yaw,
            goal.rotation.pitch,
            goal.width,
            goal.height,
            goal.isReached,
            kind,
            RotationUtil.gcd.toFloat(),
        )
    }

    override fun ticksToReach(from: Rotation, goal: AimGoal): Int {
        val delta = from.rotationDeltaTo(goal.rotation)
        val distance = delta.length()
        if (distance < RotationUtil.gcd / 2) {
            return 0
        }

        hand.speed = speed
        val width = if (abs(delta.deltaYaw) >= abs(delta.deltaPitch)) goal.width else goal.height
        return hand.ticksFor(distance, width, flickOr(goal.kind)) - 1
    }

    override fun shouldTurn(isDue: (ticks: Int) -> Boolean, ticks: Int) = (0..max(ticks, 1)).any(isDue)

    override fun adjust(point: PointInsideBox, eyes: Vec3, isExempt: (Vec3) -> Boolean) =
        point.atViewHeight(eyes).takeUnless { isExempt(it.pos) } ?: point

    private fun flickOr(kind: AimGoal.Kind) = if (kind == AimGoal.Kind.CAMERA) kind else AimGoal.Kind.FLICK

}
