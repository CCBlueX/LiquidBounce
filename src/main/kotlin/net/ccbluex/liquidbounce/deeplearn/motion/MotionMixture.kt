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

package net.ccbluex.liquidbounce.deeplearn.motion

import net.minecraft.world.phys.Vec3

private val WAYPOINT_TICKS = doubleArrayOf(
    2.0, 4.0, 6.0, 8.0, 10.0, 12.0, 14.0, 16.0, 18.0, 20.0,
    25.0, 30.0, 35.0, 40.0, 45.0, 50.0, 55.0, 60.0, 70.0, 80.0, 90.0, 100.0,
)
private const val WAYPOINT_COUNT = 22
private const val STRIDE = 8

internal class MotionMixture(val modes: Int, private val data: FloatArray) {

    fun weight(mode: Int): Double = data[mode * WAYPOINT_COUNT * STRIDE + 7].toDouble()

    fun offsetAt(mode: Int, ticks: Double): Vec3 {
        val t = ticks.coerceIn(0.0, 100.0)
        val base = mode * WAYPOINT_COUNT * STRIDE
        if (t <= WAYPOINT_TICKS[0]) {
            val part = t / WAYPOINT_TICKS[0]
            return Vec3(
                data[base] * part,
                data[base + 1] * part,
                data[base + 2] * part,
            )
        }
        val high = upperWaypointIndex(t)
        val low = high - 1
        val part = (t - WAYPOINT_TICKS[low]) / (WAYPOINT_TICKS[high] - WAYPOINT_TICKS[low])
        val i0 = base + low * STRIDE
        val i1 = base + high * STRIDE
        return Vec3(
            lerp(data[i0], data[i1], part),
            lerp(data[i0 + 1], data[i1 + 1], part),
            lerp(data[i0 + 2], data[i1 + 2], part),
        )
    }

    fun sampleAt(mode: Int, ticks: Double, out: DoubleArray) {
        val t = ticks.coerceIn(0.0, 100.0)
        val base = mode * WAYPOINT_COUNT * STRIDE
        if (t <= WAYPOINT_TICKS[0]) {
            val part = t / WAYPOINT_TICKS[0]
            out[0] = data[base] * part
            out[1] = data[base + 1] * part
            out[2] = data[base + 2] * part
            out[3] = lerp(0.05f, data[base + 3], part)
            out[4] = lerp(0.05f, data[base + 4], part)
            out[5] = lerp(0.05f, data[base + 5], part)
            out[6] = data[base + 6] * part
            return
        }
        val high = upperWaypointIndex(t)
        val low = high - 1
        val part = (t - WAYPOINT_TICKS[low]) / (WAYPOINT_TICKS[high] - WAYPOINT_TICKS[low])
        val i0 = base + low * STRIDE
        val i1 = base + high * STRIDE
        for (c in 0..6) {
            out[c] = lerp(data[i0 + c], data[i1 + c], part)
        }
    }

    private fun upperWaypointIndex(ticks: Double): Int {
        for (i in 1 until WAYPOINT_COUNT) {
            if (ticks <= WAYPOINT_TICKS[i]) {
                return i
            }
        }
        return WAYPOINT_COUNT - 1
    }

    private fun lerp(a: Float, b: Float, part: Double): Double = a + (b - a) * part
}
