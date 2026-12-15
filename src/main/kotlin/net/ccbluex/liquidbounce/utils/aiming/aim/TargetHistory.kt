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

import net.ccbluex.liquidbounce.utils.math.toRadians
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt

internal class TargetHistory(private val capacity: Int) {

    private val seenYaw = FloatArray(capacity)
    private val seenPitch = FloatArray(capacity)

    var count = 0
        private set

    fun reset() {
        count = 0
    }

    fun record(yaw: Float, pitch: Float, jumpThreshold: Float, allowJump: Boolean = true): Boolean {
        val moved = hypot((yaw - seenYaw[0]) * cos(pitch.toRadians()), pitch - seenPitch[0])
        val jumped = allowJump && count > 0 && moved > jumpThreshold
        if (jumped) {
            count = 0
        }
        seenYaw.copyInto(seenYaw, 1, 0, capacity - 1)
        seenPitch.copyInto(seenPitch, 1, 0, capacity - 1)
        seenYaw[0] = yaw
        seenPitch[0] = pitch
        count = min(count + 1, capacity)
        return jumped
    }

    fun yawAt(index: Int) = seenYaw[index]

    fun pitchAt(index: Int) = seenPitch[index]

    fun speedYaw(delay: Int, span: Int, limit: Float = Float.POSITIVE_INFINITY) =
        speed(seenYaw, delay, span, limit)

    fun speedPitch(delay: Int, span: Int, limit: Float = Float.POSITIVE_INFINITY) =
        speed(seenPitch, delay, span, limit)

    private fun speed(seen: FloatArray, delay: Int, span: Int, limit: Float) = if (span > 0) {
        ((seen[delay] - seen[delay + span]) / span).coerceIn(-limit, limit)
    } else {
        0f
    }

}

internal class GcdCarry {

    private var carry = 0f

    fun reset() {
        carry = 0f
    }

    fun quantize(degrees: Float, step: Float, resetOnZero: Boolean = false): Float {
        if (resetOnZero && degrees == 0f) {
            carry = 0f
            return 0f
        }
        val wanted = degrees + carry
        val counts = (wanted / step).roundToInt()
        carry = wanted - counts * step
        return counts * step
    }

}
