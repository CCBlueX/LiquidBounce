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
import kotlin.math.min

class HumanAim(parent: ModeValueGroup<*>) : Aim(
    "Human",
    parent,
    listOf("Sigmoid", "Interpolation", "Acceleration"),
) {

    private val speed by float("Speed", 1f, 0.3f..3f, "x")
    private val reaction by intRange("Reaction", 2..4, 0..10, "ticks")
    private val precision by float("Precision", 0.4f, 0f..1f)

    private val hand = Hand(Random())
    private val pursuit = Pursuit(Random())
    private var isPursuing = false

    override fun turn(view: Rotation, goal: AimGoal, isFresh: Boolean): RotationDelta {
        hand.speed = speed
        hand.reaction = reaction
        pursuit.speed = speed
        pursuit.reaction = reaction
        pursuit.precision = precision
        val pursues = goal.kind == AimGoal.Kind.ENTITY
        if (isFresh || pursues != isPursuing) {
            if (pursues) pursuit.reset() else hand.reset(goal.kind)
        }
        isPursuing = pursues

        val step = RotationUtil.gcd.toFloat()
        return if (pursues) {
            pursuit.step(
                view.yaw, view.pitch, goal.rotation.yaw, goal.rotation.pitch, goal.width, goal.height, goal.isReached,
                step,
            )
        } else {
            hand.step(
                view.yaw,
                view.pitch,
                goal.rotation.yaw,
                goal.rotation.pitch,
                goal.width,
                goal.height,
                goal.isReached,
                goal.kind,
                step,
            )
        }
    }

    override fun ticksToReach(from: Rotation, goal: AimGoal): Int {
        val delta = from.rotationDeltaTo(goal.rotation)
        val distance = delta.length()
        if (distance < RotationUtil.gcd / 2) {
            return 0
        }

        hand.speed = speed
        hand.reaction = reaction
        pursuit.speed = speed
        val width = if (abs(delta.deltaYaw) >= abs(delta.deltaPitch)) goal.width else goal.height
        val ticks = if (goal.kind == AimGoal.Kind.ENTITY) {
            pursuit.ticksFor(distance, width)
        } else {
            hand.ticksFor(distance, width, goal.kind)
        }
        return hand.reactionFor(goal.kind).first + ticks - 1
    }

    override fun adjust(point: PointInsideBox, eyes: Vec3, isExempt: (Vec3) -> Boolean): PointInsideBox {
        val box = point.box
        val center = box.center
        val share = min(1.0, 2.0 * (1.0 - precision)) / 2
        val inner = Vec3(
            center.x + (point.x() - center.x).coerceIn(-box.xsize * share, box.xsize * share),
            point.y(),
            center.z + (point.z() - center.z).coerceIn(-box.zsize * share, box.zsize * share),
        )
        return PointInsideBox(inner, box).atViewHeight(eyes).takeUnless { isExempt(it.pos) } ?: point
    }

}
