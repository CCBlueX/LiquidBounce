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
import net.minecraft.util.Mth
import java.util.random.RandomGenerator
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sqrt

class Pursuit(private val random: RandomGenerator) {

    var speed = 1f
    var reaction = 2..4
    var precision = 0.4f

    private val seenYaw = FloatArray(HISTORY)
    private val seenPitch = FloatArray(HISTORY)
    private var seen = 0
    private var reactIn = 0
    private var gain = 0f
    private var mood = 1f
    private var lag = 1
    private var moodIn = 0
    private var along = 1f
    private var across = 0f
    private var velocityYaw = 0f
    private var velocityPitch = 0f
    private var carryYaw = 0f
    private var carryPitch = 0f
    private var besideFor = 0

    private val pull
        get() = min(PULL * speed, 0.9f)

    fun reset() {
        seen = 0
        reactIn = nextReaction()
        moodIn = 0
        along = 1f
        across = 0f
        besideFor = 0
        rest()
    }

    fun ticksFor(distance: Float, width: Float): Int {
        var left = distance
        var velocity = 0f
        var ticks = 0
        while (left > max(width / 2, 0.5f) && ticks < 60) {
            val change = (left * pull - velocity) * INERTIA
            velocity += min(change, THRUST * speed)
            left -= velocity
            ticks++
        }
        return max(1, ticks)
    }

    @Suppress("LongParameterList")
    fun step(
        viewYaw: Float,
        viewPitch: Float,
        goalYaw: Float,
        goalPitch: Float,
        width: Float,
        height: Float,
        isReached: Boolean,
        step: Float,
    ): RotationDelta {
        remember(viewYaw + Mth.wrapDegrees(goalYaw - viewYaw), goalPitch, max(width, height) * 2f)
        if (reactIn > 0) {
            reactIn--
            return RotationDelta(0f, 0f)
        }
        if (moodIn-- <= 0) {
            gain = 0.3f + 0.4f * precision + random.nextGaussian().toFloat().coerceIn(-2f, 2f) * 0.1f
            mood = exp(random.nextGaussian().toFloat() * 0.6f).coerceIn(0.4f, 2.5f)
            moodIn = random.nextInt(30, 121)
            lag = (nextReaction() * (1f - max(0f, 2f * precision - 1f))).roundToInt()
        }

        val delay = min(SIGHT_DELAY, seen - 1)
        val late = min(max(lag, delay), seen - 1)
        val span = min(2, seen - 1 - late)
        val goalSpeedYaw = if (span > 0) (seenYaw[late] - seenYaw[late + span]) / span else 0f
        val goalSpeedPitch = if (span > 0) (seenPitch[late] - seenPitch[late + span]) * PITCH_GAIN / span else 0f
        val errorYaw = seenYaw[delay] + goalSpeedYaw * delay * LEAD - viewYaw
        val errorPitch = seenPitch[delay] + goalSpeedPitch * delay * LEAD - viewPitch

        val isMoving = hypot(goalSpeedYaw, goalSpeedPitch) >= MOVING
        val toleranceYaw = max(width * hold(isMoving), step / 2)
        val tolerancePitch = max(height * 0.1f, step / 2)
        val isLoose = mayTrail(isReached, isMoving)
        val isHeld = isLoose && abs(errorYaw) <= toleranceYaw && abs(errorPitch) <= tolerancePitch
        if (isHeld && !isMoving) {
            rest()
            return RotationDelta(0f, 0f)
        }

        val correction = if (isHeld) 0f else pull
        val slack = if (isLoose) 1f else 0f
        val landingYaw = toleranceYaw * (0.7f - 0.2f * precision) * slack
        val landingPitch = tolerancePitch / 2 * slack
        val changeYaw = (goalSpeedYaw * gain + beyond(errorYaw, landingYaw) * correction - velocityYaw) * INERTIA
        val changePitch =
            (goalSpeedPitch * gain + beyond(errorPitch, landingPitch) * correction - velocityPitch) * INERTIA
        val change = hypot(changeYaw, changePitch)
        val speedsUp = hypot(velocityYaw + changeYaw, velocityPitch + changePitch) > hypot(velocityYaw, velocityPitch)
        val limit = if (speedsUp && change > THRUST * speed) THRUST * speed / change else 1f
        velocityYaw += changeYaw * limit
        velocityPitch += changePitch * limit

        val fresh = sqrt(1f - NOISE_KEEP * NOISE_KEEP)
        along = 1f + (along - 1f) * NOISE_KEEP + random.nextGaussian().toFloat() * MOTOR_NOISE * fresh
        across = across * NOISE_KEEP + random.nextGaussian().toFloat() * CROSS_NOISE * mood * fresh
        val moveYaw = velocityYaw * along - velocityPitch * across + carryYaw
        val movePitch = velocityPitch * along + velocityYaw * across + carryPitch
        val countsYaw = (moveYaw / step).roundToInt()
        val countsPitch = (movePitch / step).roundToInt()
        carryYaw = moveYaw - countsYaw * step
        carryPitch = movePitch - countsPitch * step
        return RotationDelta(countsYaw * step, countsPitch * step)
    }

    private fun rest() {
        velocityYaw = 0f
        velocityPitch = 0f
        carryYaw = 0f
        carryPitch = 0f
    }

    private fun mayTrail(isReached: Boolean, isMoving: Boolean): Boolean {
        besideFor = if (isReached) 0 else besideFor + 1
        return isReached || isMoving && precision < 0.5f && besideFor <= BESIDE
    }

    private fun hold(isMoving: Boolean): Float {
        val still = 1f - (1f - STILL) * max(0f, 2f * precision - 1f)
        return (0.7f - 0.4f * precision) * if (isMoving) 1f else still
    }

    private fun beyond(error: Float, tolerance: Float) =
        if (abs(error) <= tolerance) 0f else error - sign(error) * tolerance

    private fun remember(yaw: Float, pitch: Float, size: Float) {
        val moved = hypot((yaw - seenYaw[0]) * cos(Math.toRadians(pitch.toDouble())).toFloat(), pitch - seenPitch[0])
        if (seen > 0 && moved > max(JUMP, size)) {
            seen = 0
            reactIn = max(reactIn, nextReaction())
        }
        seenYaw.copyInto(seenYaw, 1, 0, HISTORY - 1)
        seenPitch.copyInto(seenPitch, 1, 0, HISTORY - 1)
        seenYaw[0] = yaw
        seenPitch[0] = pitch
        seen = min(seen + 1, HISTORY)
    }

    private fun nextReaction() = random.nextInt(reaction.first, reaction.last + 1)

    private companion object {
        const val HISTORY = 13
        const val SIGHT_DELAY = 1
        const val JUMP = 8f
        const val MOVING = 0.3f
        const val BESIDE = 8
        const val STILL = 0.4f
        const val PULL = 0.6f
        const val INERTIA = 0.8f
        const val THRUST = 9f
        const val LEAD = 0.7f
        const val PITCH_GAIN = 0.5f
        const val MOTOR_NOISE = 0.15f
        const val CROSS_NOISE = 0.12f
        const val NOISE_KEEP = 0.8f
    }

}
