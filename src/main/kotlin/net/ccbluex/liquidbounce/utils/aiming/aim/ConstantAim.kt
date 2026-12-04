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

import net.ccbluex.liquidbounce.config.types.CurveValue.Axis.Companion.axis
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
import net.ccbluex.liquidbounce.utils.kotlin.random
import net.minecraft.util.Mth
import net.minecraft.world.phys.Vec3
import org.joml.Vector2f
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

class ConstantAim(
    parent: ModeValueGroup<*>,
    hasPoint: Boolean = false,
) : Aim("Constant", parent, listOf("Linear")) {

    private val horizontalTurnSpeed by floatRange("HorizontalTurnSpeed", 180f..180f, 0f..180f, "°/tick")
    private val verticalTurnSpeed by floatRange("VerticalTurnSpeed", 180f..180f, 0f..180f, "°/tick")
    private val acceleration by floatRange("Acceleration", 180f..180f, 1f..180f, "°/tick²")
    private val speedCurve = curve(
        "SpeedCurve",
        mutableListOf(Vector2f(0f, 100f), Vector2f(100f, 100f)),
        xAxis = "Turn progress (%)" axis 0f..100f,
        yAxis = "Turn speed (%)" axis 5f..100f,
    )
    private val shortTurnSpeed by float("ShortTurnSpeed", 1f, 0.05f..1f, "x")
    private val farTargetSpeed by float("FarTargetSpeed", 1f, 0.05f..1f, "x")
    private val onTargetSpeed by float("OnTargetSpeed", 1f, 0.05f..1f, "x")
    private val height = if (hasPoint) tree(PointProcessorHeight(this)) else null
    private val delay = if (hasPoint) PointProcessorDelay(this) else null
    private val deadzone = if (hasPoint) PointProcessorDeadzone(this) else null
    private val gaussian = if (hasPoint) tree(PointProcessorGaussian(this)) else null

    private var turn: Turn? = null

    private inner class Turn(
        val origin: Rotation,
        val yawSpeed: Float,
        val pitchSpeed: Float,
        val acceleration: Float,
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

        fun step(view: Rotation, goal: AimGoal, velocity: RotationDelta, whole: Float): RotationDelta {
            val rest = view.rotationDeltaTo(goal.rotation)
            val length = rest.length()
            if (length == 0f) {
                return rest
            }

            var share = speedCurve.transform((1f - length / whole) * 100f) / 100f *
                Mth.lerp(min(whole / 90f, 1f), shortTurnSpeed, 1f) *
                Mth.lerp(((goal.distance - 3f) / 3f).coerceIn(0f, 1f), 1f, farTargetSpeed)
            if (goal.isReached) {
                share *= onTargetSpeed
            }

            val yaw = min(abs(rest.deltaYaw), abs(rest.deltaYaw) / length * yawSpeed * share)
            val pitch = min(abs(rest.deltaPitch), abs(rest.deltaPitch) / length * pitchSpeed * share)
            val wanted = RotationDelta(Math.copySign(yaw, rest.deltaYaw), Math.copySign(pitch, rest.deltaPitch))
            return if (acceleration < 180f) accelerate(velocity, wanted, rest) else wanted
        }

        private fun accelerate(velocity: RotationDelta, wanted: RotationDelta, rest: RotationDelta): RotationDelta {
            val brake = min(1f, sqrt(2f * acceleration * rest.length()) / wanted.length().coerceAtLeast(1e-3f))
            val yaw = wanted.deltaYaw * brake - velocity.deltaYaw
            val pitch = wanted.deltaPitch * brake - velocity.deltaPitch
            val limit = min(1f, acceleration / Mth.length(yaw, pitch).coerceAtLeast(1e-3f))
            return RotationDelta(
                land(velocity.deltaYaw + yaw * limit, rest.deltaYaw),
                land(velocity.deltaPitch + pitch * limit, rest.deltaPitch),
            )
        }

        private fun land(step: Float, rest: Float) = if (step * rest > 0f && abs(step) > abs(rest)) rest else step

        fun turnsOnto(from: Rotation, goal: AimGoal): Int {
            var view = from
            var last = velocity
            var whole = whole
            repeat(400) { turns ->
                if (view.rotationDeltaLengthTo(goal.rotation) < 1e-3f) {
                    return turns
                }

                whole = whole(view, goal.rotation, whole)
                last = step(view, goal, last, whole)
                if (last.length() == 0f) {
                    return Int.MAX_VALUE / 2
                }
                view = view.add(last.deltaPitch, last.deltaYaw)
            }
            return Int.MAX_VALUE / 2
        }
    }

    override fun turn(view: Rotation, goal: AimGoal, isFresh: Boolean): RotationDelta {
        val last = turn?.takeIf { !isFresh && it.isAt(view) }
        val turn = last?.takeUnless { it.isOver(goal) } ?: Turn(
            view,
            horizontalTurnSpeed.random(),
            verticalTurnSpeed.random(),
            acceleration.random(),
            last?.velocity ?: RotationDelta(0f, 0f),
        ).also { this.turn = it }

        turn.whole = turn.whole(view, goal.rotation, turn.whole)
        val step = turn.step(view, goal, turn.velocity, turn.whole)
        turn.from = view
        turn.view = view.add(step.deltaPitch, step.deltaYaw)
        turn.velocity = step
        turn.isDone = turn.view.rotationDeltaLengthTo(goal.rotation) < 1e-3f
        return step
    }

    override fun ticksToReach(from: Rotation, goal: AimGoal): Int {
        val turn = turn
        if (turn != null && from != turn.view && turn.wasAt(from)) {
            return turn.turnsOnto(turn.view, goal)
        }

        val last = turn?.takeIf { it.isAt(from) }
        val next = last?.takeUnless { it.isOver(goal) } ?: Turn(
            from,
            horizontalTurnSpeed.start,
            verticalTurnSpeed.start,
            acceleration.start,
            last?.velocity ?: RotationDelta(0f, 0f),
        )
        return max(0, next.turnsOnto(from, goal) - 1)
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
