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
import net.minecraft.util.Mth
import java.util.random.RandomGenerator
import kotlin.math.abs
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

    private val history = TargetHistory(HISTORY)
    private var reactIn = 0
    private var gain = 0f
    private var mood = 1f
    private var lag = 1
    private var moodIn = 0
    private var along = 1f
    private var across = 0f
    private var velocityYaw = 0f
    private var velocityPitch = 0f
    private val carryYaw = GcdCarry()
    private val carryPitch = GcdCarry()
    private var besideFor = 0

    private val sharp
        get() = max(0f, 2f * precision - 1f)

    private val pull
        get() = min((PULL + 0.15f * sharp) * speed, 0.9f)

    private val thrust
        get() = (THRUST + 3f * sharp) * speed

    fun reset() {
        history.reset()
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
            velocity += min(change, thrust)
            left -= velocity
            ticks++
        }
        return max(1, ticks)
    }

    fun step(view: Rotation, goal: AimGoal, step: Float): RotationDelta {
        remember(
            view.yaw + Mth.wrapDegrees(goal.rotation.yaw - view.yaw),
            goal.rotation.pitch,
            max(goal.width, goal.height) * 2f,
        )
        if (reactIn > 0) {
            reactIn--
            return RotationDelta(0f, 0f)
        }
        if (moodIn-- <= 0) {
            refreshMood()
        }

        val observed = observeTarget(view)
        val isMoving = hypot(observed.speedYaw, observed.speedPitch) >= MOVING
        val toleranceYaw = max(goal.width * holdShare(precision, sharp, isMoving), step / 2)
        val tolerancePitch = max(goal.height * 0.1f, step / 2)
        val isLoose = mayTrail(goal.isReached, isMoving)
        val isHeld = isLoose && abs(observed.errorYaw) <= toleranceYaw && abs(observed.errorPitch) <= tolerancePitch
        if (isHeld && !isMoving) {
            rest()
            return RotationDelta(0f, 0f)
        }

        accelerate(observed, toleranceYaw, tolerancePitch, isHeld, isLoose)
        return quantizeStep(step)
    }

    private fun refreshMood() {
        gain = 0.3f + 0.4f * precision + random.nextGaussian().toFloat().coerceIn(-2f, 2f) * 0.1f
        mood = exp(random.nextGaussian().toFloat() * 0.6f).coerceIn(0.4f, 2.5f)
        moodIn = random.nextInt(30, 121)
        lag = (nextReaction() * (1f - sharp)).roundToInt()
    }

    private fun observeTarget(view: Rotation): Observation {
        val delay = min(SIGHT_DELAY, history.count - 1)
        val late = min(max(lag, delay), history.count - 1)
        val span = min(2, history.count - 1 - late)
        val goalSpeedYaw = history.speedYaw(late, span)
        val pitchGain = Mth.lerp(sharp, PITCH_GAIN, 0.85f)
        val goalSpeedPitch = history.speedPitch(late, span) * pitchGain
        val errorYaw = history.yawAt(delay) + goalSpeedYaw * delay * LEAD - view.yaw
        val errorPitch = history.pitchAt(delay) + goalSpeedPitch * delay * LEAD - view.pitch
        return Observation(goalSpeedYaw, goalSpeedPitch, errorYaw, errorPitch)
    }

    private fun accelerate(
        observed: Observation,
        toleranceYaw: Float,
        tolerancePitch: Float,
        isHeld: Boolean,
        isLoose: Boolean,
    ) {
        val correction = if (isHeld) 0f else pull
        val slack = if (isLoose) 1f else 0f
        val landingYaw = toleranceYaw * (0.7f - 0.2f * precision) * slack
        val landingPitch = tolerancePitch / 2 * slack
        val changeYaw =
            (observed.speedYaw * gain + beyond(observed.errorYaw, landingYaw) * correction - velocityYaw) * INERTIA
        val changePitch =
            (observed.speedPitch * gain + beyond(observed.errorPitch, landingPitch) * correction - velocityPitch) *
                INERTIA
        val change = hypot(changeYaw, changePitch)
        val speedsUp = hypot(velocityYaw + changeYaw, velocityPitch + changePitch) > hypot(velocityYaw, velocityPitch)
        val limit = if (speedsUp && change > thrust) thrust / change else 1f
        velocityYaw += changeYaw * limit
        velocityPitch += changePitch * limit
    }

    private fun quantizeStep(step: Float): RotationDelta {
        val fresh = sqrt(1f - NOISE_KEEP * NOISE_KEEP)
        val crossNoise = CROSS_NOISE * (1f - 0.55f * sharp)
        along = 1f + (along - 1f) * NOISE_KEEP + random.nextGaussian().toFloat() * MOTOR_NOISE * fresh
        across = across * NOISE_KEEP + random.nextGaussian().toFloat() * crossNoise * mood * fresh
        val moveYaw = velocityYaw * along - velocityPitch * across
        val movePitch = velocityPitch * along + velocityYaw * across
        return RotationDelta(carryYaw.quantize(moveYaw, step), carryPitch.quantize(movePitch, step))
    }

    private class Observation(
        val speedYaw: Float,
        val speedPitch: Float,
        val errorYaw: Float,
        val errorPitch: Float,
    )

    private fun rest() {
        velocityYaw = 0f
        velocityPitch = 0f
        carryYaw.reset()
        carryPitch.reset()
    }

    private fun mayTrail(isReached: Boolean, isMoving: Boolean): Boolean {
        besideFor = if (isReached) 0 else besideFor + 1
        return isReached || isMoving && precision < 0.5f && besideFor <= BESIDE
    }

    private fun remember(yaw: Float, pitch: Float, size: Float) {
        if (history.record(yaw, pitch, max(JUMP, size))) {
            rest()
            reactIn = max(reactIn, nextReaction())
        }
    }

    private fun nextReaction() = random.nextInt(reaction.first, reaction.last + 1)

    private companion object {
        const val HISTORY = 13
        const val SIGHT_DELAY = 1
        const val JUMP = 8f
        const val MOVING = 0.3f
        const val BESIDE = 8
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

private fun holdShare(precision: Float, sharp: Float, isMoving: Boolean): Float {
    val still = 1f - 0.6f * sharp
    val moving = 0.7f - 0.4f * precision - 0.1f * sharp
    return moving * if (isMoving) 1f else still
}

private fun beyond(error: Float, tolerance: Float) =
    if (abs(error) <= tolerance) 0f else error - sign(error) * tolerance
