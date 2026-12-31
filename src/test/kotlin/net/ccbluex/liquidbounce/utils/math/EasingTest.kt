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
package net.ccbluex.liquidbounce.utils.math

import kotlin.test.Test
import kotlin.test.assertEquals

class EasingTest {

    @Test
    fun `zero duration completes immediately for every easing`() {
        val start = 1000L
        for (easing in Easing.entries) {
            assertEquals(1f, easing.getFactor(start, start, 0f), easing.name)
            assertEquals(1f, easing.getFactor(start, start + 1, 0f), easing.name)
        }
    }

    @Test
    fun `negative or fractional zero duration completes when started`() {
        val start = 1000L
        for (easing in Easing.entries.filter { it != Easing.NONE }) {
            assertEquals(0f, easing.getFactor(start, start - 1, -1f), easing.name)
            assertEquals(1f, easing.getFactor(start, start, -1f), easing.name)
            assertEquals(1f, easing.getFactor(start, start + 1, -1f), easing.name)
        }
    }

    @Test
    fun `positive durations keep their interpolation`() {
        assertEquals(0.5f, Easing.LINEAR.getFactor(1000L, 1250L, 500f))
        assertEquals(0.75f, Easing.QUAD_OUT.getFactor(1000L, 1250L, 500f))
        assertEquals(1f, Easing.QUAD_OUT.getFactor(1000L, 1500L, 500f))
        assertEquals(0f, Easing.QUAD_OUT.getFactor(1000L, 999L, 500f))
    }

}
