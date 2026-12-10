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
import net.ccbluex.liquidbounce.utils.math.toRadians
import net.minecraft.SharedConstants
import net.minecraft.util.Mth
import java.util.random.RandomGenerator
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sqrt

class Hand(private val random: RandomGenerator) {

    var speed = 1f

    var reaction = 2..4

    private var kind = AimGoal.Kind.ENTITY

    fun reactionFor(kind: AimGoal.Kind) = when (kind) {
        AimGoal.Kind.ENTITY -> reaction
        AimGoal.Kind.BLOCK, AimGoal.Kind.CAMERA -> 0..min(1, reaction.last)
        AimGoal.Kind.FLICK -> 0..0
    }

    private val slowYaw = anisotropy()
    private val slowPitch = anisotropy()

    private val yaw = Axis()
    private val pitch = Axis()
    private val history = GoalHistory()
    private var reactIn = 0
    private var lookIn = 0
    private var pauseIn = 0
    private var following = false
    private var tilt = 0f

    private var isOnPoint = false

    fun reset(kind: AimGoal.Kind) {
        this.kind = kind
        yaw.reset()
        pitch.reset()
        history.reset()
        reactIn = nextReaction()
        lookIn = 0
        pauseIn = 0
        following = false
        tilt = random.nextGaussian().toFloat() * TILT
        isOnPoint = false
    }

    fun step(
        view: Rotation,
        goal: AimGoal,
        step: Float,
        kind: AimGoal.Kind = goal.kind,
    ): RotationDelta {
        val isLetGo = kind == AimGoal.Kind.CAMERA && this.kind == AimGoal.Kind.CAMERA
        this.kind = kind
        val nearYaw = view.yaw + Mth.wrapDegrees(goal.rotation.yaw - view.yaw)
        val size = if (kind == AimGoal.Kind.FLICK) 0f else max(goal.width, goal.height) * 2f
        if (history.record(nearYaw, goal.rotation.pitch, size, isCamera = isLetGo)) {
            reactIn = max(reactIn, nextReaction())
        }
        if (kind == AimGoal.Kind.FLICK && goal.isReached && goal.width > 0f) {
            yaw.reset()
            pitch.reset()
            return RotationDelta(0f, 0f)
        }

        if (pauseIn > 0) pauseIn--
        val isIdle = yaw.busy() == 0 && pitch.busy() == 0
        val waitsForLook = lookIn > 0 && when (kind) {
            AimGoal.Kind.FLICK -> false
            AimGoal.Kind.CAMERA -> !isIdle
            AimGoal.Kind.BLOCK -> !isIdle || goal.isReached
            AimGoal.Kind.ENTITY -> true
        }
        when {
            reactIn > 0 -> reactIn--
            waitsForLook -> lookIn--
            else -> look(view, goal, step)
        }

        val (moveYaw, movePitch) = nextMoveWithNoise()
        var turnYaw = yaw.counts(moveYaw, step)
        val isBox = kind.isBlock && goal.width > 0f
        if (isBox && !isOnPoint && turnYaw != 0f && abs(nearYaw - view.yaw - turnYaw) < step / 2) {
            turnYaw -= sign(turnYaw) * step
        }
        return RotationDelta(turnYaw, pitch.counts(movePitch, step))
    }

    private fun nextMoveWithNoise(): Pair<Float, Float> {
        var moveYaw = yaw.next()
        var movePitch = pitch.next()
        if (moveYaw != 0f || movePitch != 0f) {
            val along = random.nextGaussian().toFloat() * MOTOR_NOISE
            val across = tilt + random.nextGaussian().toFloat() * CROSS_NOISE
            val noiseYaw = moveYaw * along - movePitch * across
            val noisePitch = movePitch * along + moveYaw * across
            moveYaw += noiseYaw
            movePitch += noisePitch
            if (following) {
                moveYaw += random.nextGaussian().toFloat() * BASE_NOISE
                movePitch += random.nextGaussian().toFloat() * BASE_NOISE
            }
        }
        return moveYaw to movePitch
    }

    fun ticksFor(distance: Float, width: Float, kind: AimGoal.Kind = AimGoal.Kind.ENTITY): Int {
        val pace = when (kind) {
            AimGoal.Kind.CAMERA -> speed * RELEASE_SPEED
            AimGoal.Kind.BLOCK -> speed * BLOCK_SPEED
            AimGoal.Kind.FLICK -> speed * REHEARSED_SPEED
            AimGoal.Kind.ENTITY -> speed
        }
        val seconds = (FITTS_A + FITTS_B * log2(distance / max(width, MIN_WIDTH) + 1f)) / pace
        return max(1, (seconds / TICK).roundToInt())
    }

    private fun look(view: Rotation, goal: AimGoal, step: Float) {
        lookIn = random.nextInt(LOOK.first, LOOK.last + 1)

        val raw = history.velocity(kind)
        following = !kind.isBlock && hypot(raw.yaw, raw.pitch) >= MOVING
        val velocity = if (following) {
            raw
        } else {
            yaw.pursue(0f)
            pitch.pursue(0f)
            TargetVelocity(raw.delay, 0f, 0f)
        }
        val share = holdShare(kind)
        val toleranceYaw = max(goal.width * share, step / 2)
        val tolerancePitch = max(goal.height * share, step / 2)
        val busy = max(yaw.busy(), pitch.busy())
        val wait = max(busy, pauseIn)
        if (wait > 0 && isWithinUrgentWindow(velocity, wait, view, toleranceYaw, tolerancePitch)) {
            return
        }

        val ticks = submovementTicks(view, goal, velocity, busy)
        val whole = ceil(ticks).toInt()
        val lead = if (following) whole + LEAD else whole
        val baseGain = if (kind == AimGoal.Kind.CAMERA) CAMERA_PURSUIT_GAIN else PURSUIT_GAIN
        val gain = baseGain * (1f + random.nextGaussian().toFloat() * PURSUIT_GAIN_SPREAD).coerceIn(0.5f, 1.5f)
        val driftYaw = velocity.yaw * gain
        val driftPitch = velocity.pitch * gain
        val errorYaw = history.predictedYaw(velocity, lead, kind) - view.yaw - yaw.ahead(lead, driftYaw)
        val errorPitch = history.predictedPitch(velocity, lead, kind) - view.pitch - pitch.ahead(lead, driftPitch)
        if (abs(errorYaw) <= toleranceYaw && abs(errorPitch) <= tolerancePitch &&
            (goal.isReached || goal.width == 0f)
        ) {
            isOnPoint = false
            return
        }

        applySubmovement(goal, errorYaw, errorPitch, toleranceYaw, tolerancePitch, ticks, step)
        yaw.pursue(driftYaw)
        pitch.pursue(driftPitch)
        val extraPause = if (following && kind != AimGoal.Kind.CAMERA) {
            random.nextInt(PAUSE.first, PAUSE.last + 1)
        } else {
            0
        }
        pauseIn = whole + extraPause
        tilt = tilt * TILT_KEEP + random.nextGaussian().toFloat() * TILT * sqrt(1f - TILT_KEEP * TILT_KEEP)
    }

    private fun isWithinUrgentWindow(
        velocity: TargetVelocity,
        wait: Int,
        view: Rotation,
        toleranceYaw: Float,
        tolerancePitch: Float,
    ): Boolean {
        val missYaw = history.predictedYaw(velocity, wait, kind) - view.yaw - yaw.ahead(wait)
        val missPitch = history.predictedPitch(velocity, wait, kind) - view.pitch - pitch.ahead(wait)
        return abs(missYaw) <= toleranceYaw * URGENT && abs(missPitch) <= tolerancePitch * URGENT
    }

    private fun submovementTicks(view: Rotation, goal: AimGoal, velocity: TargetVelocity, busy: Int): Float {
        val nowYaw = history.currentYaw(velocity) - view.yaw - yaw.ahead(busy)
        val nowPitch = history.currentPitch(velocity) - view.pitch - pitch.ahead(busy)
        val distance = hypot(nowYaw, nowPitch)
        val slow = if (distance > 0f) 1f + (slowYaw * nowYaw + slowPitch * nowPitch) / distance else 1f
        val size = if (abs(nowYaw) >= abs(nowPitch)) goal.width else goal.height
        val fitts = ticksFor(distance, size, kind) * PRIMARY_SHARE
        val minTicks = when (kind) {
            AimGoal.Kind.FLICK -> 1f
            AimGoal.Kind.CAMERA -> if (distance < 3f) 1f else 2f
            AimGoal.Kind.BLOCK -> if (distance < 2f) 1f else 2f
            AimGoal.Kind.ENTITY -> MIN_SUBMOVEMENT.toFloat()
        }
        return max(minTicks, fitts * slow) * exp(random.nextGaussian() * DURATION_SPREAD).toFloat()
    }

    private fun applySubmovement(
        goal: AimGoal,
        errorYaw: Float,
        errorPitch: Float,
        toleranceYaw: Float,
        tolerancePitch: Float,
        ticks: Float,
        step: Float,
    ) {
        val needYaw = abs(errorYaw) > toleranceYaw
        val needPitch = abs(errorPitch) > tolerancePitch
        val isMissed = kind.isBlock && !(needYaw || needPitch)
        val direct = isMissed || kind == AimGoal.Kind.CAMERA && hypot(errorYaw, errorPitch) < 3f
        val along = alongScale(kind, direct, random)
        val floorYaw = if (needYaw && goal.width > 0f) LANDING_FLOOR else 0f
        val floorPitch = if (needPitch && goal.height > 0f) LANDING_FLOOR else 0f
        val landYaw = errorYaw * along + random.nextGaussian().toFloat() * floorYaw
        val landPitch = errorPitch * along + random.nextGaussian().toFloat() * floorPitch
        isOnPoint = isMissed
        yaw.submove(landYaw, needYaw || isMissed, ticks, step)
        pitch.submove(landPitch, needPitch || isMissed, ticks, step)
    }

    private fun anisotropy() =
        (ANISOTROPY.start + random.nextFloat() * (ANISOTROPY.endInclusive - ANISOTROPY.start)) *
            if (random.nextBoolean()) 1f else -1f

    private fun nextReaction() = reactionFor(kind).let { random.nextInt(it.first, it.last + 1) }

    private class GoalHistory {
        private val seenYaw = FloatArray(HISTORY)
        private val seenPitch = FloatArray(HISTORY)
        private var seen = 0
        private var seenSize = 0f

        fun reset() {
            seen = 0
            seenSize = 0f
        }

        fun record(yaw: Float, pitch: Float, size: Float, isCamera: Boolean): Boolean {
            val moved = hypot((yaw - seenYaw[0]) * cos(pitch.toRadians()), pitch - seenPitch[0])
            val jumped = !isCamera && seen > 0 && moved > max(JUMP, min(size, seenSize))
            if (jumped) {
                seen = 0
            }
            seenYaw.copyInto(seenYaw, 1, 0, HISTORY - 1)
            seenPitch.copyInto(seenPitch, 1, 0, HISTORY - 1)
            seenYaw[0] = yaw
            seenPitch[0] = pitch
            seen = min(seen + 1, HISTORY)
            seenSize = size
            return jumped
        }

        fun velocity(kind: AimGoal.Kind): TargetVelocity {
            val isInstant = kind.isBlock || kind == AimGoal.Kind.CAMERA
            val delay = if (isInstant) 0 else min(PERCEPTION_DELAY, seen - 1)
            val span = min(VELOCITY_SPAN, seen - 1 - delay)
            val limit = if (kind == AimGoal.Kind.CAMERA) MAX_CAMERA_PURSUIT else MAX_PURSUIT
            val pitchGain = if (kind == AimGoal.Kind.CAMERA) 1f else PITCH_GAIN
            return TargetVelocity(
                delay,
                goalSpeed(seenYaw, delay, span, limit),
                goalSpeed(seenPitch, delay, span, limit) * pitchGain,
            )
        }

        fun currentYaw(velocity: TargetVelocity) = seenYaw[velocity.delay] + velocity.yaw * velocity.delay

        fun currentPitch(velocity: TargetVelocity) = seenPitch[velocity.delay] + velocity.pitch * velocity.delay

        fun predictedYaw(velocity: TargetVelocity, ahead: Int, kind: AimGoal.Kind): Float {
            val shift = if (kind == AimGoal.Kind.CAMERA) ahead else ahead - 1
            return seenYaw[velocity.delay] + velocity.yaw * (velocity.delay + shift)
        }

        fun predictedPitch(velocity: TargetVelocity, ahead: Int, kind: AimGoal.Kind): Float {
            val shift = if (kind == AimGoal.Kind.CAMERA) ahead else ahead - 1
            return seenPitch[velocity.delay] + velocity.pitch * (velocity.delay + shift)
        }

        private fun goalSpeed(seen: FloatArray, delay: Int, span: Int, limit: Float) = if (span > 0) {
            ((seen[delay] - seen[delay + span]) / span).coerceIn(-limit, limit)
        } else {
            0f
        }
    }

    private class TargetVelocity(val delay: Int, val yaw: Float, val pitch: Float)

    private class Axis {
        private var driftFrom = 0f
        private var driftTo = 0f
        private var driftTick = RAMP
        private val amplitude = FloatArray(SUBMOVEMENTS)
        private val duration = FloatArray(SUBMOVEMENTS)
        private val elapsed = IntArray(SUBMOVEMENTS)
        private var carry = 0f

        fun reset() {
            driftFrom = 0f
            driftTo = 0f
            driftTick = RAMP
            duration.fill(0f)
            elapsed.fill(0)
            carry = 0f
        }

        private fun drift(tick: Int) = drift(driftFrom, driftTo, tick)

        private fun drift(from: Float, to: Float, tick: Int) = if (tick >= RAMP) {
            to * COAST.pow(tick - RAMP)
        } else {
            from + (to - from) * minimumJerk(tick / RAMP.toFloat())
        }

        fun pursue(velocity: Float) {
            driftFrom = drift(driftTick)
            driftTo = velocity
            driftTick = 0
        }

        fun busy(): Int {
            var ticks = 0
            for (i in 0 until SUBMOVEMENTS) {
                ticks = max(ticks, ceil(duration[i] - elapsed[i]).toInt())
            }
            return ticks
        }

        fun ahead(ticks: Int, drift: Float = Float.NaN): Float {
            var degrees = 0f
            val from = drift(driftTick)
            for (i in 1..ticks) {
                degrees += if (drift.isNaN()) drift(driftTick + i) else drift(from, drift, i)
            }
            for (i in 0 until SUBMOVEMENTS) {
                if (elapsed[i] < duration[i]) {
                    val end = min((elapsed[i] + ticks) / duration[i], 1f)
                    degrees += amplitude[i] * (progress(end) - progress(elapsed[i] / duration[i]))
                }
            }
            return degrees
        }

        fun submove(degrees: Float, needed: Boolean, ticks: Float, step: Float) {
            if (!needed && abs(degrees) < step) {
                return
            }
            val distance = if (abs(degrees) < step) step * sign(degrees) else degrees
            var slot = 0
            for (i in 1 until SUBMOVEMENTS) {
                if (duration[i] - elapsed[i] < duration[slot] - elapsed[slot]) slot = i
            }
            if (elapsed[slot] < duration[slot]) {
                amplitude[slot] *= 1f - progress(elapsed[slot] / duration[slot])
                amplitude[slot] += distance
            } else {
                amplitude[slot] = distance
            }
            duration[slot] = ticks
            elapsed[slot] = 0
        }

        fun next(): Float {
            if (driftTick < MAX_DRIFT_TICKS) driftTick++
            var degrees = drift(driftTick)
            for (i in 0 until SUBMOVEMENTS) {
                if (elapsed[i] < duration[i]) {
                    val t = duration[i]
                    degrees += amplitude[i] * (progress(min((elapsed[i] + 1) / t, 1f)) - progress(elapsed[i] / t))
                    elapsed[i]++
                }
            }
            return degrees
        }

        fun counts(degrees: Float, step: Float): Float {
            if (degrees == 0f) {
                carry = 0f
                return 0f
            }
            val wanted = degrees + carry
            val counts = (wanted / step).roundToInt()
            carry = wanted - counts * step
            return counts * step
        }
    }

    private companion object {
        const val TICK = 1f / SharedConstants.TICKS_PER_SECOND

        const val FITTS_A = 0.06f
        const val FITTS_B = 0.09f
        const val MIN_WIDTH = 1f

        const val HISTORY = 8
        const val PERCEPTION_DELAY = 1
        const val VELOCITY_SPAN = 2

        val LOOK = 2..3

        val PAUSE = 0..2

        const val LEAD = 1

        const val URGENT = 1.5f

        const val PURSUIT_GAIN = 0.5f
        const val CAMERA_PURSUIT_GAIN = 0.9f
        const val PURSUIT_GAIN_SPREAD = 0.3f
        const val PITCH_GAIN = 0.5f

        const val RAMP = 3

        const val COAST = 0.8f
        const val MAX_DRIFT_TICKS = 100

        const val MIN_SUBMOVEMENT = 3

        const val PRIMARY_SHARE = 0.8f

        const val SKEW = 0.7f
        const val SUBMOVEMENTS = 3

        const val RELEASE_SPEED = 2.6f

        const val BLOCK_SPEED = 1.5f
        const val REHEARSED_SPEED = 4.4f

        const val LANDING_FLOOR = 0.25f

        const val TILT = 0.06f
        const val TILT_KEEP = 0.6f
        const val DURATION_SPREAD = 0.12

        val ANISOTROPY = 0.1f..0.25f

        const val MOTOR_NOISE = 0.2f
        const val CROSS_NOISE = 0.05f

        const val BASE_NOISE = 0.12f

        const val JUMP = 8f

        const val MOVING = 0.3f

        const val MAX_PURSUIT = 6f
        const val MAX_CAMERA_PURSUIT = 25f

        fun minimumJerk(t: Float) = t * t * t * (10f + t * (6f * t - 15f))

        fun progress(t: Float) = minimumJerk(t.pow(SKEW))
    }

}

private val AimGoal.Kind.isBlock
    get() = this == AimGoal.Kind.BLOCK || this == AimGoal.Kind.FLICK

private fun holdShare(kind: AimGoal.Kind) = if (kind == AimGoal.Kind.FLICK) 0f else 0.3f

private fun alongScale(kind: AimGoal.Kind, direct: Boolean, random: RandomGenerator): Float {
    if (direct) {
        return 1f
    }
    val undershoot = if (kind == AimGoal.Kind.CAMERA) 0.03f else 0.04f
    return 1f - (undershoot + random.nextGaussian().toFloat() * 0.03f).coerceIn(-0.03f, 0.15f) +
        random.nextGaussian().toFloat() * 0.05f
}
