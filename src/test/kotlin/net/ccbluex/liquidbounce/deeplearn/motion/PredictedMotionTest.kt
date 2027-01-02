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
import kotlin.test.Test
import kotlin.test.assertEquals

class PredictedMotionTest {

    private val motion = PredictedMotion(
        path = floatArrayOf(0f, 0f, 0f, 1f, 2f, -4f, 3f, 2f, -8f),
        shouldShoot = true,
        memory = DoubleArray(0),
    )

    @Test
    fun `offset on a game tick is the row of that tick`() {
        assertEquals(Vec3(0.0, 0.0, 0.0), motion.offsetAt(0.0))
        assertEquals(Vec3(1.0, 2.0, -4.0), motion.offsetAt(1.0))
        assertEquals(Vec3(3.0, 2.0, -8.0), motion.offsetAt(2.0))
    }

    @Test
    fun `offset between two game ticks is linear`() {
        assertEquals(Vec3(0.25, 0.5, -1.0), motion.offsetAt(0.25))
        assertEquals(Vec3(2.0, 2.0, -6.0), motion.offsetAt(1.5))
    }

    @Test
    fun `offset is held at both ends`() {
        assertEquals(motion.offsetAt(0.0), motion.offsetAt(-3.5))
        assertEquals(motion.offsetAt(2.0), motion.offsetAt(2.5))
        assertEquals(motion.offsetAt(2.0), motion.offsetAt(400.0))
    }
}
