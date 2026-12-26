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
import net.ccbluex.liquidbounce.utils.math.sigmoid
import java.util.random.RandomGenerator
import kotlin.math.abs
import kotlin.math.asinh
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.sinh
import kotlin.math.sqrt
import kotlin.math.tanh

internal val NO_TURN = RotationDelta(0f, 0f)

internal val AimGoal.halfWidth get() = (width / 2).coerceIn(1f, 20f)

private val AimGoal.halfHeight get() = (height / 2).coerceIn(1f, 20f)

private fun AimGoal.contains(view: Rotation): Boolean {
    val error = view.rotationDeltaTo(rotation)
    return abs(error.deltaYaw) <= halfWidth && abs(error.deltaPitch) <= halfHeight
}

internal class Hand(private val random: RandomGenerator) {

    var precision = 0.5f
    var mouseStep = 0.065f

    private val memory = HandNetwork.rest()
    private var lastView: Rotation? = null
    private var lastSeen: AimGoal? = null
    private var lastPlace: Rotation? = null
    private var wantedTurn = NO_TURN
    private var leftover = NO_TURN
    private var idleTicks = 0

    fun turn(view: Rotation, goal: AimGoal, isPlace: Boolean): RotationDelta {
        var along = NO_TURN
        if (isPlace) {
            along = lastPlace?.rotationDeltaTo(goal.rotation)?.takeIf { it.length() < 10f } ?: NO_TURN
            lastSeen = goal
        } else if (lastView == null) {
            repeat(8) { HandNetwork.step(features(view, NO_TURN, sight = null), memory) }
        }
        lastPlace = goal.rotation.takeIf { isPlace }
        val moved = lastSeen?.rotation?.rotationDeltaTo(goal.rotation) ?: NO_TURN
        val from = view.add(x = along.deltaPitch, y = along.deltaYaw)
        lastView?.rotationDeltaTo(view)?.let { turned ->
            collectLeftover(turned)
            lookAgain(from, turned)
        }
        val drawn = turn(view, from, Sight(goal, moved))
        wantedTurn = if (drawn == NO_TURN) drawn else drawn + leftover
        return along + wantedTurn
    }

    private fun collectLeftover(turned: RotationDelta) {
        if (wantedTurn != NO_TURN) {
            leftover = (wantedTurn - turned).takeIf { it.length() < 0.5f } ?: NO_TURN
        }
    }

    private fun lookAgain(view: Rotation, turned: RotationDelta) {
        val isIdle = turned == NO_TURN && lastSeen?.contains(view) == false
        idleTicks = if (isIdle) idleTicks + 1 else 0
        if (idleTicks == 6) {
            memory.fill(0f)
            idleTicks = 0
        }
    }

    fun follow(view: Rotation, sight: Sight?): RotationDelta {
        lastPlace = null
        wantedTurn = NO_TURN
        return turn(view, view, sight)
    }

    private fun turn(view: Rotation, from: Rotation, sight: Sight?): RotationDelta {
        val turned = lastView?.rotationDeltaTo(view) ?: NO_TURN
        lastView = from
        lastSeen = sight?.goal
        return draw(HandNetwork.step(features(from, turned, sight), memory))
    }

    private fun features(view: Rotation, turned: RotationDelta, sight: Sight?): FloatArray {
        val features = FloatArray(HandNetwork.FEATURES)
        features[4] = squash(turned.deltaYaw)
        features[5] = squash(turned.deltaPitch)
        if (sight != null) {
            val seen = sight.goal
            val error = view.rotationDeltaTo(seen.rotation)
            val besideYaw = error.deltaYaw / seen.halfWidth
            val besidePitch = error.deltaPitch / seen.halfHeight
            features[0] = squash(error.deltaYaw)
            features[1] = squash(error.deltaPitch)
            features[2] = besideYaw.coerceIn(-3f, 3f)
            features[3] = besidePitch.coerceIn(-3f, 3f)
            features[6] = squash(sight.moved.deltaYaw)
            features[7] = squash(sight.moved.deltaPitch)
            features[8] = squash(sight.passed.deltaYaw)
            features[9] = squash(sight.passed.deltaPitch)
            features[10] = ln(seen.halfWidth)
            features[11] = ln(seen.halfHeight)
            features[12] = if (besideYaw * besideYaw + besidePitch * besidePitch <= 1f) 1f else 0f
            features[13] = 1f
            for ((tick, change) in sight.ahead.withIndex()) {
                features[14 + 2 * tick] = squash(change.deltaYaw)
                features[15 + 2 * tick] = squash(change.deltaPitch)
            }
        }
        features[18] = precision
        features[19] = ln(mouseStep.coerceIn(0.01f, 2f) / 0.15f)
        return features
    }

    private fun draw(output: FloatArray): RotationDelta {
        val mixtures = HandNetwork.mixtures
        val rests = 6 * mixtures
        if (random.nextFloat() < sigmoid(output[rests])) {
            return NO_TURN
        }
        val isYawAtRest = random.nextFloat() < sigmoid(output[rests + 1])
        val isPitchAtRest = !isYawAtRest && random.nextFloat() < sigmoid(output[rests + 2])
        val choice = choose(output, mixtures)
        val mean = mixtures + 2 * choice
        val scale = 3 * mixtures + 2 * choice
        val correlation = tanh(output[5 * mixtures + choice]) * 0.95f
        val first = random.nextGaussian().toFloat()
        val second = correlation * first + sqrt(1f - correlation * correlation) * random.nextGaussian().toFloat()
        val turn = limit(
            stretch(output[mean] + exp(output[scale].coerceIn(-5f, 1.5f)) * first),
            stretch(output[mean + 1] + exp(output[scale + 1].coerceIn(-5f, 1.5f)) * second),
        )
        return RotationDelta(
            deltaYaw = if (isYawAtRest) 0f else turn.deltaYaw,
            deltaPitch = if (isPitchAtRest) 0f else turn.deltaPitch,
        )
    }

    private fun limit(yaw: Float, pitch: Float): RotationDelta {
        val speed = hypot(yaw, pitch)
        val share = if (speed > 45f) (75f - 30f * exp((45f - speed) / 30f)) / speed else 1f
        return RotationDelta(yaw * share, pitch * share)
    }

    private fun choose(output: FloatArray, mixtures: Int): Int {
        val highest = (0 until mixtures).maxOf { output[it] }
        var left = random.nextFloat() * (0 until mixtures).sumOf { exp((output[it] - highest).toDouble()) }.toFloat()
        for (i in 0 until mixtures) {
            left -= exp(output[i] - highest)
            if (left <= 0f) {
                return i
            }
        }
        return mixtures - 1
    }

    private fun squash(degrees: Float) = asinh(degrees * 2f)

    private fun stretch(value: Float) = sinh(value) / 2f

}
