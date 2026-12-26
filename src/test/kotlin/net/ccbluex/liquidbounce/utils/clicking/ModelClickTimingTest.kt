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
package net.ccbluex.liquidbounce.utils.clicking

import it.unimi.dsi.fastutil.longs.LongArrayList
import java.util.Random
import kotlin.test.Test
import kotlin.test.assertEquals

class ModelClickTimingTest {

    private fun ModelClickTiming.intervals(vararg start: Long): List<Long> {
        val random = Random(1L)
        val recent = LongArrayList(start)
        return List(12) {
            nextInterval(recent, recent.sum(), 1..1, random).also(recent::add)
        }
    }

    @Test
    fun `each model clicks as it did in PyTorch`() {
        assertEquals(
            listOf<Long>(90, 67, 58, 64, 288, 20, 179, 105, 330, 221, 57, 90),
            ModelClickTiming.BUTTERFLY.intervals(0),
        )
        assertEquals(
            listOf<Long>(109, 98, 90, 99, 186, 35, 278, 208, 138, 195, 101, 96),
            ModelClickTiming.JITTER.intervals(),
        )
    }

}
