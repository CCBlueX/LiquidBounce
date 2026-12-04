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

import net.ccbluex.liquidbounce.config.types.CurveValue.Axis.Companion.axis
import net.ccbluex.liquidbounce.config.types.group.ModeValueGroup
import net.ccbluex.liquidbounce.config.types.group.ToggleableValueGroup
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.aiming.data.RotationDelta
import net.ccbluex.liquidbounce.utils.aiming.point.PointInsideBox
import net.ccbluex.liquidbounce.utils.aiming.point.features.PointProcessor
import net.ccbluex.liquidbounce.utils.aiming.point.features.PointProcessorDelay
import net.ccbluex.liquidbounce.utils.aiming.point.features.PointProcessorGaussian
import net.ccbluex.liquidbounce.utils.aiming.point.features.PointProcessorHeight
import net.ccbluex.liquidbounce.utils.aiming.point.features.PointProcessorLazy
import net.ccbluex.liquidbounce.utils.aiming.utils.RotationUtil
import net.ccbluex.liquidbounce.utils.aiming.utils.RotationUtil.angleDifference
import net.ccbluex.liquidbounce.utils.kotlin.random
import net.minecraft.util.Mth
import net.minecraft.world.phys.Vec3
import org.joml.Vector2f
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

class ConstantAim(
    parent: ModeValueGroup<*>,
    hasPoint: Boolean = false,
) : Aim("Constant", parent, listOf("Linear")) {

    private val horizontalTurnSpeed by floatRange("HorizontalTurnSpeed", 180f..180f, 0f..180f, "°/tick")
    private val verticalTurnSpeed by floatRange("VerticalTurnSpeed", 180f..180f, 0f..180f, "°/tick")
    private var shares: FloatArray? = null
    private val curve = curve(
        "Curve",
        mutableListOf(Vector2f(0f, 100f), Vector2f(100f, 100f)),
        xAxis = "Turn" axis 0f..100f,
        yAxis = "Speed" axis 5f..100f,
    ).apply { onChanged { shares = null } }
    private val dynamic = tree(Dynamic())
    private val height = if (hasPoint) tree(PointProcessorHeight(this)) else null
    private val processors = if (hasPoint) {
        arrayOf<PointProcessor>(
            tree(PointProcessorDelay(this)),
            tree(PointProcessorLazy(this)),
            tree(PointProcessorGaussian(this)),
        )
    } else {
        emptyArray()
    }

    private var turn: Turn? = null

    private inner class Dynamic : ToggleableValueGroup(this, "Dynamic", false) {
        private val smallTurns by float("Angle", 0.4f, 0.05f..1f, "x")

        private val farTargets by float("Distance", 0.6f, 0.05f..1f, "x")

        private val onTarget by float("OnTarget", 0.3f, 0.05f..1f, "x")

        fun share(degrees: Float, goal: AimGoal): Float {
            if (!enabled) {
                return 1f
            }

            val share = Mth.lerp(min(degrees / 90f, 1f), smallTurns, 1f) *
                Mth.lerp(((goal.distance - 3f) / 3f).coerceIn(0f, 1f), 1f, farTargets)
            return if (goal.isReached) share * onTarget else share
        }
    }

    private inner class Turn(
        val start: Rotation,
        val ticks: Int,
        val yawSpeed: Float,
        val pitchSpeed: Float,
        val pace: Float,
        val isReached: Boolean,
    ) {
        var tick = 0
        var goal = start

        var from = start
        var view = start
        var step = 0f

        fun continues(view: Rotation, goal: Rotation) = tick < ticks && follows(goal) &&
            (view == this.view || isAt(view, this.view, RotationUtil.gcd.toFloat()))

        fun isUnderWay(view: Rotation, goal: Rotation) = tick > 0 && follows(goal) && view != this.view &&
            isAt(view, from, 1e-3f)

        private fun follows(goal: Rotation) = this.goal.rotationDeltaLengthTo(goal) <= max(step, pace)

        private fun isAt(view: Rotation, other: Rotation, tolerance: Float) =
            abs(angleDifference(view.yaw, other.yaw)) <= tolerance && abs(view.pitch - other.pitch) <= tolerance

        fun toward(view: Rotation, goal: Rotation, nth: Int): RotationDelta {
            val progress = if (nth >= ticks) 1f else progress(nth.toFloat() / ticks)
            val path = start.rotationDeltaTo(goal)
            return view.rotationDeltaTo(start.add(path.deltaPitch * progress, path.deltaYaw * progress))
        }

        fun limit(step: RotationDelta) = RotationDelta(
            step.deltaYaw.coerceIn(-yawSpeed, yawSpeed),
            step.deltaPitch.coerceIn(-pitchSpeed, pitchSpeed),
        )

        fun ticksLeft(view: Rotation, goal: Rotation): Int {
            var at = view
            var cut = RotationDelta(0f, 0f)
            for (next in tick + 1..ticks) {
                val wanted = toward(at, goal, next)
                val step = limit(wanted)
                at = at.add(step.deltaPitch, step.deltaYaw)
                cut = RotationDelta(wanted.deltaYaw - step.deltaYaw, wanted.deltaPitch - step.deltaPitch)
            }

            val rest = if (cut.deltaYaw == 0f && cut.deltaPitch == 0f) {
                0
            } else {
                ticks(abs(cut.deltaYaw), abs(cut.deltaPitch), yawSpeed, pitchSpeed)
            }
            return ticks - tick - 1 + rest
        }
    }

    override fun turn(view: Rotation, goal: AimGoal, isFresh: Boolean): RotationDelta {
        val target = goal.rotation
        val turn = this.turn?.takeIf {
            !isFresh && it.continues(view, target) && (!dynamic.enabled || it.isReached == goal.isReached)
        } ?: plan(view, goal).also { this.turn = it }

        turn.tick++
        val delta = turn.limit(turn.toward(view, target, turn.tick))
        turn.goal = target
        turn.from = view
        turn.view = view.add(delta.deltaPitch, delta.deltaYaw)
        turn.step = delta.length()
        return delta
    }

    override fun ticksToReach(from: Rotation, goal: AimGoal): Int {
        val to = goal.rotation
        val delta = from.rotationDeltaTo(to)
        val yaw = abs(delta.deltaYaw)
        val pitch = abs(delta.deltaPitch)
        val share = dynamic.share(delta.length(), goal)
        val yawSpeed = horizontalTurnSpeed.start * share
        val pitchSpeed = verticalTurnSpeed.start * share
        if (yaw > 0f && yawSpeed == 0f || pitch > 0f && pitchSpeed == 0f) {
            return Int.MAX_VALUE / 2
        }

        val turn = turn
        if (turn != null && turn.isUnderWay(from, to)) {
            return turn.ticksLeft(turn.view, to) + 1
        }
        if (turn != null && turn.continues(from, to)) {
            return turn.ticksLeft(from, to)
        }

        return ticks(yaw, pitch, yawSpeed, pitchSpeed) - 1
    }

    override fun adjust(point: PointInsideBox, eyes: Vec3, isExempt: (Vec3) -> Boolean): PointInsideBox {
        var adjusted = point
        if (height?.enabled == true) {
            height.process(point, eyes).takeUnless { isExempt(it.pos) }?.let { adjusted = it }
        }
        for (processor in processors) {
            if (processor.enabled) {
                adjusted = processor.process(adjusted, eyes)
            }
        }
        return adjusted
    }

    private fun plan(view: Rotation, goal: AimGoal): Turn {
        val delta = view.rotationDeltaTo(goal.rotation)
        val share = dynamic.share(delta.length(), goal)
        val yawSpeed = horizontalTurnSpeed.random() * share
        val pitchSpeed = verticalTurnSpeed.random() * share
        val ticks = ticks(abs(delta.deltaYaw), abs(delta.deltaPitch), yawSpeed, pitchSpeed)
        return Turn(view, ticks, yawSpeed, pitchSpeed, delta.length() / ticks, goal.isReached)
    }

    private fun ticks(yawAngle: Float, pitchAngle: Float, yawSpeed: Float, pitchSpeed: Float): Int {
        val yaw = if (yawSpeed > 0f) yawAngle else 0f
        val pitch = if (pitchSpeed > 0f) pitchAngle else 0f

        val slack = 1.0001f
        val linear = max(
            if (yaw > 0f) yaw / yawSpeed else 0f,
            if (pitch > 0f) pitch / pitchSpeed else 0f,
        )
        return fewest(max(1, ceil(linear / slack).toInt())) { ticks ->
            val share = largestShare(ticks) / slack
            share * yaw <= yawSpeed && share * pitch <= pitchSpeed
        }
    }

    private fun largestShare(ticks: Int): Float {
        var largest = 0f
        var before = 0f
        for (tick in 1..ticks) {
            val now = if (tick == ticks) 1f else progress(tick.toFloat() / ticks)
            largest = max(largest, abs(now - before))
            before = now
        }
        return largest
    }

    private inline fun fewest(least: Int, fits: (Int) -> Boolean): Int {
        if (fits(least)) {
            return least
        }

        var low = least
        var high = least * 2
        while (!fits(high)) {
            low = high
            high *= 2
        }
        while (high - low > 1) {
            val middle = (low + high) / 2
            if (fits(middle)) high = middle else low = middle
        }
        return high
    }

    private fun progress(time: Float): Float {
        val shares = shares ?: FloatArray(65).also { shares ->
            for (sample in 1..64) {
                shares[sample] = shares[sample - 1] + curve.transform((sample - 0.5f) * 100f / 64)
            }
            for (sample in 1..64) {
                shares[sample] /= shares[64]
            }
            this.shares = shares
        }
        val at = time.coerceIn(0f, 1f) * 64
        val sample = min(at.toInt(), 63)
        return Mth.lerp(at - sample, shares[sample], shares[sample + 1])
    }

}
