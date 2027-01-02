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

import net.ccbluex.agent.math.Vec3
import net.ccbluex.liquidbounce.deeplearn.motion.MotionMixture
import net.ccbluex.liquidbounce.deeplearn.motion.PredictedMotion
import kotlin.test.Test
import kotlin.test.assertEquals

class AutoBowAiMixtureTest {

    private val mixture = AutoBowAiMixture(
        motion = PredictedMotion(floatArrayOf(9f, 10f, 11f), shouldShoot = false, memory = DoubleArray(0)),
        mixture = MotionMixture(1, FloatArray(22 * 8) { it % 8 + 1f }),
        origin = Vec3.ZERO,
        age = 0,
        staleTicks = 0,
    )

    @Test
    fun `every axis stays what it is`() {
        assertEquals(Vec3(1.0, 2.0, 3.0), mixture.offsetAt(0, 4.0))
        assertEquals(Vec3(4.0, 5.0, 6.0), mixture.deviationAt(0, 4.0))
        assertEquals(7.0, mixture.correlationAt(0, 4.0))
        assertEquals(8.0, mixture.weight(0))
        assertEquals(Vec3(9.0, 10.0, 11.0), mixture.offsetAt(4.0))
    }
}
