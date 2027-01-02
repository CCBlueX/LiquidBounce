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
package net.ccbluex.liquidbounce.utils.aiming.data

import net.ccbluex.liquidbounce.test.MinecraftBootstrap
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import kotlin.math.atan
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SurfaceTest {

    companion object {
        init {
            MinecraftBootstrap.ensureInitialized()
        }
    }

    private val surface = Surface(AABB(-0.5, 0.0, 4.0, 0.5, 2.0, 5.0), throughWalls = true)
    private val eyes = Vec3(0.0, 1.0, 0.0)

    @Test
    fun `a rotation hits up to the edge of the box`() {
        val edge = Math.toDegrees(atan(0.5 / 4.0)).toFloat()

        assertTrue(surface.isHitBy(eyes, Rotation(edge - 0.1f, 0f)))
        assertFalse(surface.isHitBy(eyes, Rotation(edge + 0.1f, 0f)))
        assertFalse(surface.isHitBy(eyes, Rotation(180f, 0f)))
    }

    @Test
    fun `every rotation hits from inside the box`() {
        assertTrue(surface.isHitBy(Vec3(0.0, 1.0, 4.5), Rotation(123f, 45f)))
    }

    @Test
    fun `the size is how far the view may turn to both sides`() {
        val half = Math.toDegrees(atan(0.5 / 4.0)).toFloat()

        assertEquals(2 * half, surface.sizeAround(Rotation(0f, 0f), eyes).deltaYaw, 0.5f)
        assertEquals(4f, surface.sizeAround(Rotation(half - 2f, 0f), eyes).deltaYaw, 0.5f)
        assertEquals(0f, surface.sizeAround(Rotation(half + 2f, 0f), eyes).deltaYaw)
    }

    @Test
    fun `the block below leaves room in every direction`() {
        val floor = Surface(AABB(-0.5, -1.0, -0.5, 0.5, -1.0, 0.5), throughWalls = true)
        val size = floor.sizeAround(Rotation(0f, 90f), eyes)

        assertEquals(2 * Math.toDegrees(atan(0.5 / 2.0)).toFloat(), size.deltaPitch, 0.5f)
        assertTrue(size.deltaYaw > 300f)
    }
}
