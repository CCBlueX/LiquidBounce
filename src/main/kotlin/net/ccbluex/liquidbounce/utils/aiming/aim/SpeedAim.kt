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
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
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
import net.ccbluex.liquidbounce.utils.aiming.point.features.PointProcessorDeadzone
import net.ccbluex.liquidbounce.utils.aiming.point.features.PointProcessorDelay
import net.ccbluex.liquidbounce.utils.aiming.point.features.PointProcessorGaussian
import net.ccbluex.liquidbounce.utils.aiming.point.features.PointProcessorHeight
import net.ccbluex.liquidbounce.utils.aiming.utils.RotationUtil
import net.ccbluex.liquidbounce.utils.aiming.utils.RotationUtil.angleDifference
import net.minecraft.world.phys.Vec3
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

abstract class SpeedAim(
    name: String,
    parent: ModeValueGroup<*>,
    aliases: List<String>,
    hasPoint: Boolean,
    limits: SpeedAim.(direction: String) -> Limits,
) : Aim(name, parent, aliases) {

    fun interface Limits {
        fun pace(isSlowest: Boolean): Pace
    }

    fun interface Pace {
        fun step(rest: Float, length: Float, progress: Float, velocity: Float): Float
    }

    private val horizontal = limits("Horizontal")
    private val vertical = limits("Vertical")
    private val height = if (hasPoint) tree(PointProcessorHeight(this)) else null
    private val delay = if (hasPoint) PointProcessorDelay(this) else null
    private val deadzone = if (hasPoint) PointProcessorDeadzone(this) else null
    private val gaussian = if (hasPoint) tree(PointProcessorGaussian(this)) else null

    private var turn: Turn? = null

    fun along(rest: Float, length: Float, speed: Float) =
        Math.copySign(min(abs(rest), abs(rest) / length * speed), rest)

    private inner class Turn(
        val origin: Rotation,
        val yaw: Pace,
        val pitch: Pace,
        var velocity: RotationDelta,
    ) {
        var from = origin
        var view = origin
        var whole = 0f
        var isDone = false

        fun isOver(goal: AimGoal) = isDone && !goal.isReached

        fun whole(view: Rotation, goal: Rotation, whole: Float) = max(
            whole,
            max(origin.rotationDeltaLengthTo(goal), view.rotationDeltaLengthTo(goal)),
        )

        fun isAt(view: Rotation) = view == this.view || isAt(view, this.view, RotationUtil.gcd.toFloat())

        fun wasAt(view: Rotation) = isAt(view, from, 1e-3f)

        private fun isAt(view: Rotation, other: Rotation, tolerance: Float) =
            abs(angleDifference(view.yaw, other.yaw)) <= tolerance && abs(view.pitch - other.pitch) <= tolerance

        fun step(view: Rotation, goal: Rotation, velocity: RotationDelta, whole: Float): RotationDelta {
            val rest = view.rotationDeltaTo(goal)
            val length = rest.length()
            if (length == 0f) {
                return rest
            }

            val progress = 1f - length / whole
            return RotationDelta(
                yaw.step(rest.deltaYaw, length, progress, velocity.deltaYaw),
                pitch.step(rest.deltaPitch, length, progress, velocity.deltaPitch),
            )
        }

        fun turnsOnto(from: Rotation, goal: Rotation): Int {
            var view = from
            var last = velocity
            var whole = whole
            repeat(400) { turns ->
                if (view.rotationDeltaLengthTo(goal) < 1e-3f) {
                    return turns
                }

                whole = whole(view, goal, whole)
                last = step(view, goal, last, whole)
                if (last.length() == 0f) {
                    return Int.MAX_VALUE / 2
                }
                view = view.add(last.deltaPitch, last.deltaYaw)
            }
            return Int.MAX_VALUE / 2
        }
    }

    private fun begin(view: Rotation, last: Turn?, isSlowest: Boolean) =
        Turn(view, horizontal.pace(isSlowest), vertical.pace(isSlowest), last?.velocity ?: RotationDelta(0f, 0f))

    override fun turn(view: Rotation, goal: AimGoal, isFresh: Boolean): RotationDelta {
        val last = turn?.takeIf { !isFresh && it.isAt(view) }
        val turn = last?.takeUnless { it.isOver(goal) } ?: begin(view, last, false).also { this.turn = it }

        turn.whole = turn.whole(view, goal.rotation, turn.whole)
        val step = turn.step(view, goal.rotation, turn.velocity, turn.whole)
        turn.from = view
        turn.view = view.add(step.deltaPitch, step.deltaYaw)
        turn.velocity = step
        turn.isDone = turn.view.rotationDeltaLengthTo(goal.rotation) < 1e-3f
        return step
    }

    override fun ticksToReach(from: Rotation, goal: AimGoal): Int {
        val turn = turn
        if (turn != null && from != turn.view && turn.wasAt(from)) {
            return turn.turnsOnto(turn.view, goal.rotation)
        }

        val last = turn?.takeIf { it.isAt(from) }
        val next = last?.takeUnless { it.isOver(goal) } ?: begin(from, last, true)
        return max(0, next.turnsOnto(from, goal.rotation) - 1)
    }

    override fun adjust(point: PointInsideBox, eyes: Vec3, isExempt: (Vec3) -> Boolean): PointInsideBox {
        var adjusted = point
        if (height?.enabled == true) {
            height.process(point, eyes).takeUnless { isExempt(it.pos) }?.let { adjusted = it }
        }
        delay?.let { adjusted = it.process(adjusted, eyes) }
        deadzone?.let { adjusted = it.process(adjusted, eyes) }
        if (gaussian?.enabled == true) {
            adjusted = gaussian.process(adjusted, eyes)
        }
        return adjusted
    }

}
