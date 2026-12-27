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

package net.ccbluex.liquidbounce.features.module.modules.combat.aimbot.autobow

import net.ccbluex.liquidbounce.utils.math.boxGaussianProb
import net.ccbluex.liquidbounce.utils.render.trajectory.TrajectoryInfo
import net.minecraft.world.phys.Vec3
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AutoBowAiBallisticsTest {

    @Test
    fun `box gaussian probability is symmetric and peaks at zero offset`() {
        val center = boxGaussianProb(0.0, 0.30, 0.30)
        val left = boxGaussianProb(-0.25, 0.30, 0.30)
        val right = boxGaussianProb(0.25, 0.30, 0.30)
        val far = boxGaussianProb(2.0, 0.30, 0.30)

        assertEquals(0.682689, center, 1e-4)
        assertEquals(left, right, 1e-9)
        assertTrue(center > left)
        assertTrue(far < 1e-5)
    }

    @Test
    fun `horizontal right vector is unit length and orthogonal to launch direction`() {
        val dir = Vec3(0.4, 0.3, 0.866).normalize()
        val right = AutoBowAiBallistics.horizontalRight(dir)

        assertEquals(1.0, right.length(), 1e-9)
        assertEquals(0.0, right.y, 1e-9)
        assertTrue(abs(right.dot(dir)) < 1e-9)

        val vertical = AutoBowAiBallistics.horizontalRight(Vec3(0.0, 1.0, 0.0))
        assertEquals(1.0, vertical.length(), 1e-9)
    }

    @Test
    fun `spread variance grows monotonically with flight time`() {
        val info = TrajectoryInfo.BOW_FULL_PULL
        val vNear = AutoBowAiBallistics.spreadVariance(info, 4.0)
        val vMid = AutoBowAiBallistics.spreadVariance(info, 12.0)
        val vFar = AutoBowAiBallistics.spreadVariance(info, 25.0)

        assertTrue(vNear > 0.0)
        assertTrue(vMid > vNear)
        assertTrue(vFar > vMid)
    }
}
