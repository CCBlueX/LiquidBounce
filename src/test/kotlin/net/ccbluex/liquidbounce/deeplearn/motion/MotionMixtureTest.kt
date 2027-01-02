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

import kotlin.test.Test
import kotlin.test.assertEquals

class MotionMixtureTest {

    private fun fixture(): MotionMixture {
        val data = FloatArray(2 * 22 * 8)
        for (wp in 0 until 22) {
            val i0 = wp * 8
            data[i0] = (wp + 1) * 2f
            data[i0 + 1] = 0.5f
            data[i0 + 2] = -(wp + 1).toFloat()
            data[i0 + 3] = 0.25f
            data[i0 + 4] = 0.15f
            data[i0 + 5] = 0.35f
            data[i0 + 6] = 0.4f
            data[i0 + 7] = 0.7f

            val i1 = (22 + wp) * 8
            data[i1] = -(wp + 1).toFloat()
            data[i1 + 7] = 0.3f
        }
        return MotionMixture(2, data)
    }

    @Test
    fun `interpolates offsets and weights cleanly across waypoints`() {
        val mixture = fixture()

        assertEquals(0.7, mixture.weight(0), 1e-5)
        assertEquals(0.3, mixture.weight(1), 1e-5)

        val t0 = mixture.offsetAt(0, 0.0)
        assertEquals(0.0, t0.x, 1e-5)
        assertEquals(0.0, t0.y, 1e-5)

        val t1 = mixture.offsetAt(0, 1.0)
        assertEquals(1.0, t1.x, 1e-5)
        assertEquals(0.25, t1.y, 1e-5)
        assertEquals(-0.5, t1.z, 1e-5)

        val t3 = mixture.offsetAt(0, 3.0)
        assertEquals(3.0, t3.x, 1e-5)
        assertEquals(0.5, t3.y, 1e-5)
        assertEquals(-1.5, t3.z, 1e-5)

        val deviation = mixture.deviationAt(0, 2.0)
        assertEquals(0.25, deviation.x, 1e-5)
        assertEquals(0.15, deviation.y, 1e-5)
        assertEquals(0.35, deviation.z, 1e-5)
        assertEquals(0.05, mixture.deviationAt(0, 0.0).x, 1e-5)
        assertEquals(0.4, mixture.correlationAt(0, 2.0), 1e-5)
    }
}
