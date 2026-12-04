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

import net.ccbluex.liquidbounce.utils.aiming.data.RotationDelta
import java.util.random.RandomGenerator
import kotlin.math.PI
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
        AimGoal.Kind.ENTITY, AimGoal.Kind.CAMERA -> reaction
        AimGoal.Kind.BLOCK -> 0..1
        AimGoal.Kind.FLICK -> 0..0
    }

    private val slowYaw = anisotropy()
    private val slowPitch = anisotropy()

    private val yaw = Axis()
    private val pitch = Axis()
    private val seenYaw = FloatArray(HISTORY)
    private val seenPitch = FloatArray(HISTORY)
    private var seen = 0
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
        seen = 0
        reactIn = nextReaction()
        lookIn = 0
        pauseIn = 0
        following = false
        tilt = random.nextGaussian().toFloat() * TILT
        isOnPoint = false
    }

    @Suppress("LongParameterList")
    fun step(
        viewYaw: Float,
        viewPitch: Float,
        goalYaw: Float,
        goalPitch: Float,
        width: Float,
        height: Float,
        reached: Boolean,
        kind: AimGoal.Kind,
        step: Float,
    ): RotationDelta {
        val isLetGo = kind == AimGoal.Kind.CAMERA && this.kind == AimGoal.Kind.CAMERA
        this.kind = kind
        val nearYaw = viewYaw + wrap(goalYaw - viewYaw)
        remember(nearYaw, goalPitch, if (kind == AimGoal.Kind.FLICK) 0f else max(width, height) * 2f, isLetGo)
        if (kind == AimGoal.Kind.FLICK && reached && width > 0f) {
            yaw.reset()
            pitch.reset()
            return RotationDelta(0f, 0f)
        }

        if (pauseIn > 0) pauseIn--
        when {
            reactIn > 0 -> reactIn--
            lookIn > 0 && kind != AimGoal.Kind.FLICK -> lookIn--
            else -> look(viewYaw, viewPitch, width, height, reached, step)
        }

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
        var turnYaw = yaw.counts(moveYaw, step)
        val isBox = kind.isBlock && width > 0f
        if (isBox && !isOnPoint && turnYaw != 0f && abs(nearYaw - viewYaw - turnYaw) < step / 2) {
            turnYaw -= sign(turnYaw) * step
        }
        return RotationDelta(turnYaw, pitch.counts(movePitch, step))
    }

    fun ticksFor(distance: Float, width: Float, kind: AimGoal.Kind = AimGoal.Kind.ENTITY): Int {
        val pace = when (kind) {
            AimGoal.Kind.CAMERA -> speed * RELEASE_SPEED
            AimGoal.Kind.FLICK -> speed * REHEARSED_SPEED
            else -> speed
        }
        val seconds = (FITTS_A + FITTS_B * log2(distance / max(width, MIN_WIDTH) + 1f)) / pace
        return max(1, (seconds / TICK).roundToInt())
    }

    @Suppress("LongParameterList", "CognitiveComplexMethod")
    private fun look(viewYaw: Float, viewPitch: Float, width: Float, height: Float, reached: Boolean, step: Float) {
        lookIn = random.nextInt(LOOK.first, LOOK.last + 1)

        val delay = if (kind == AimGoal.Kind.FLICK) 0 else min(PERCEPTION_DELAY, seen - 1)
        val span = min(VELOCITY_SPAN, seen - 1 - delay)
        var velocityYaw = goalSpeed(seenYaw, delay, span)
        var velocityPitch = goalSpeed(seenPitch, delay, span) * if (kind == AimGoal.Kind.FLICK) 1f else PITCH_GAIN
        following = hypot(velocityYaw, velocityPitch) >= MOVING
        if (!following) {
            velocityYaw = 0f
            velocityPitch = 0f
            yaw.pursue(0f)
            pitch.pursue(0f)
        }

        val toleranceYaw = max(width * HOLD_SHARE, step / 2)
        val tolerancePitch = max(height * HOLD_SHARE, step / 2)

        val busy = max(yaw.busy(), pitch.busy())
        val wait = max(busy, pauseIn)
        if (wait > 0) {
            val missYaw = seenYaw[delay] + velocityYaw * (delay + wait - 1) - viewYaw - yaw.ahead(wait)
            val missPitch = seenPitch[delay] + velocityPitch * (delay + wait - 1) - viewPitch - pitch.ahead(wait)
            if (abs(missYaw) <= toleranceYaw * URGENT && abs(missPitch) <= tolerancePitch * URGENT) {
                return
            }
        }

        val nowYaw = seenYaw[delay] + velocityYaw * delay - viewYaw - yaw.ahead(busy)
        val nowPitch = seenPitch[delay] + velocityPitch * delay - viewPitch - pitch.ahead(busy)
        val distance = hypot(nowYaw, nowPitch)
        val slow = if (distance > 0f) 1f + (slowYaw * nowYaw + slowPitch * nowPitch) / distance else 1f
        val fitts = ticksFor(distance, if (abs(nowYaw) >= abs(nowPitch)) width else height, kind) * PRIMARY_SHARE
        val ticks = max(if (kind == AimGoal.Kind.FLICK) 1f else MIN_SUBMOVEMENT.toFloat(), fitts * slow) *
            exp(random.nextGaussian() * DURATION_SPREAD).toFloat()
        val whole = ceil(ticks).toInt()
        val lead = if (following) whole + LEAD else whole
        val gain = PURSUIT_GAIN * (1f + random.nextGaussian().toFloat() * PURSUIT_GAIN_SPREAD).coerceIn(0.5f, 1.5f)
        val driftYaw = velocityYaw * gain
        val driftPitch = velocityPitch * gain
        val errorYaw = seenYaw[delay] + velocityYaw * (delay + lead - 1) - viewYaw - yaw.ahead(lead, driftYaw)
        val errorPitch =
            seenPitch[delay] + velocityPitch * (delay + lead - 1) - viewPitch - pitch.ahead(lead, driftPitch)
        if (abs(errorYaw) <= toleranceYaw && abs(errorPitch) <= tolerancePitch && (reached || width == 0f)) {
            isOnPoint = false
            return
        }

        val undershoot = if (kind == AimGoal.Kind.CAMERA) RELEASE_UNDERSHOOT else UNDERSHOOT
        val along = 1f - (undershoot + random.nextGaussian().toFloat() * UNDERSHOOT_SPREAD).coerceIn(-0.03f, 0.15f) +
            random.nextGaussian().toFloat() * SCATTER_ALONG
        val needYaw = abs(errorYaw) > toleranceYaw
        val needPitch = abs(errorPitch) > tolerancePitch
        val floorYaw = if (needYaw && width > 0f) LANDING_FLOOR else 0f
        val floorPitch = if (needPitch && height > 0f) LANDING_FLOOR else 0f
        val landYaw = errorYaw * along + random.nextGaussian().toFloat() * floorYaw
        val landPitch = errorPitch * along + random.nextGaussian().toFloat() * floorPitch
        val corrects = correctsMiss(needYaw || needPitch)
        yaw.submove(landYaw, needYaw || corrects, ticks, step)
        pitch.submove(landPitch, needPitch || corrects, ticks, step)
        yaw.pursue(driftYaw)
        pitch.pursue(driftPitch)
        pauseIn = whole + if (following) random.nextInt(PAUSE.first, PAUSE.last + 1) else 0
        tilt = tilt * TILT_KEEP + random.nextGaussian().toFloat() * TILT * sqrt(1f - TILT_KEEP * TILT_KEEP)
    }

    private fun correctsMiss(needed: Boolean): Boolean {
        val isMissed = kind.isBlock && !needed
        val corrects = isMissed && !isOnPoint
        isOnPoint = isMissed
        return corrects
    }

    private fun goalSpeed(seen: FloatArray, delay: Int, span: Int) = if (span > 0) {
        ((seen[delay] - seen[delay + span]) / span).coerceIn(-MAX_PURSUIT, MAX_PURSUIT)
    } else {
        0f
    }

    private fun remember(yaw: Float, pitch: Float, size: Float, isLetGo: Boolean) {
        val moved = hypot((yaw - seenYaw[0]) * cos(pitch * DEG_TO_RAD), pitch - seenPitch[0])
        if (seen > 0 && moved > max(JUMP, size)) {
            seen = 0
            if (!isLetGo) {
                reactIn = max(reactIn, nextReaction())
            }
        }
        seenYaw.copyInto(seenYaw, 1, 0, HISTORY - 1)
        seenPitch.copyInto(seenPitch, 1, 0, HISTORY - 1)
        seenYaw[0] = yaw
        seenPitch[0] = pitch
        seen = min(seen + 1, HISTORY)
    }

    private fun anisotropy() =
        (ANISOTROPY.start + random.nextFloat() * (ANISOTROPY.endInclusive - ANISOTROPY.start)) *
            if (random.nextBoolean()) 1f else -1f

    private fun nextReaction() = reactionFor(kind).let { random.nextInt(it.first, it.last + 1) }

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
        const val TICK = 0.05f
        const val DEG_TO_RAD = (PI / 180).toFloat()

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
        const val PURSUIT_GAIN_SPREAD = 0.3f
        const val PITCH_GAIN = 0.5f

        const val RAMP = 3

        const val COAST = 0.8f
        const val MAX_DRIFT_TICKS = 100

        const val MIN_SUBMOVEMENT = 3

        const val PRIMARY_SHARE = 0.8f

        const val SKEW = 0.7f
        const val SUBMOVEMENTS = 3

        const val UNDERSHOOT = 0.04f
        const val UNDERSHOOT_SPREAD = 0.03f
        const val SCATTER_ALONG = 0.05f

        const val RELEASE_SPEED = 2.2f
        const val RELEASE_UNDERSHOOT = 0.12f

        const val REHEARSED_SPEED = 4.4f

        const val LANDING_FLOOR = 0.25f

        const val TILT = 0.06f
        const val TILT_KEEP = 0.6f
        const val DURATION_SPREAD = 0.12

        val ANISOTROPY = 0.1f..0.25f

        const val MOTOR_NOISE = 0.2f
        const val CROSS_NOISE = 0.05f

        const val BASE_NOISE = 0.12f

        const val HOLD_SHARE = 0.3f

        const val JUMP = 8f

        const val MOVING = 0.3f

        const val MAX_PURSUIT = 6f

        fun minimumJerk(t: Float) = t * t * t * (10f + t * (6f * t - 15f))

        fun progress(t: Float) = minimumJerk(t.pow(SKEW))

        fun wrap(degrees: Float): Float {
            val wrapped = degrees % 360f
            return when {
                wrapped >= 180f -> wrapped - 360f
                wrapped < -180f -> wrapped + 360f
                else -> wrapped
            }
        }
    }

}

private val AimGoal.Kind.isBlock
    get() = this == AimGoal.Kind.BLOCK || this == AimGoal.Kind.FLICK
