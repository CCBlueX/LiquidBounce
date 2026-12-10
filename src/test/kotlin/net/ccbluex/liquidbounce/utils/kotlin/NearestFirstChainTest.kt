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

package net.ccbluex.liquidbounce.utils.kotlin

import org.joml.Vector2d
import kotlin.test.Test
import kotlin.test.assertEquals

class NearestFirstChainTest {

    private typealias Spot = Vector2d

    private data class Entry(val id: String, val at: Spot?)

    private fun distanceSqr(a: Spot, b: Spot): Double {
        val dx = a.x - b.x
        val dy = a.y - b.y
        return dx * dx + dy * dy
    }

    @Test
    fun `follows the chain instead of the distance to the start`() {
        val near = Spot(1.0, 1.0)
        val besideNear = Spot(1.0, 2.0)
        val closeToStart = Spot(2.0, 0.0)

        val ordered = listOf(closeToStart, near, besideNear)
            .nearestFirstChain(Spot(0.0, 0.0), { it }) { a, b -> distanceSqr(a, b) }

        assertEquals(listOf(near, besideNear, closeToStart), ordered)
    }

    @Test
    fun `entries without a position come last in their original order`() {
        val entries = listOf(
            Entry("far", Spot(2.0, 0.0)),
            Entry("missing1", null),
            Entry("near", Spot(1.0, 0.0)),
            Entry("missing2", null),
        )

        val ordered = entries.nearestFirstChain(Spot(0.0, 0.0), { it.at }) { a, b -> distanceSqr(a, b) }

        assertEquals(listOf("near", "far", "missing1", "missing2"), ordered.map { it.id })
    }

    @Test
    fun `equally distant entries keep their original order`() {
        val entries = listOf(
            Entry("east", Spot(1.0, 0.0)),
            Entry("north", Spot(0.0, 1.0)),
            Entry("west", Spot(-1.0, 0.0)),
        )

        val ordered = entries.nearestFirstChain(Spot(0.0, 0.0), { it.at }) { a, b -> distanceSqr(a, b) }

        assertEquals(listOf("east", "north", "west"), ordered.map { it.id })
    }

    @Test
    fun `entries without a position keep their original order when a near one overtakes them`() {
        val entries = listOf(
            Entry("missing1", null),
            Entry("missing2", null),
            Entry("near", Spot(1.0, 0.0)),
        )

        val ordered = entries.nearestFirstChain(Spot(0.0, 0.0), { it.at }) { a, b -> distanceSqr(a, b) }

        assertEquals(listOf("near", "missing1", "missing2"), ordered.map { it.id })
    }

    @Test
    fun `equally distant entries keep their original order when a nearer one overtakes them`() {
        val entries = listOf(
            Entry("tied1", Spot(2.0, 0.0)),
            Entry("tied2", Spot(2.0, 0.0)),
            Entry("near", Spot(0.0, 1.0)),
        )

        val ordered = entries.nearestFirstChain(Spot(0.0, 0.0), { it.at }) { a, b -> distanceSqr(a, b) }

        assertEquals(listOf("near", "tied1", "tied2"), ordered.map { it.id })
    }

    @Test
    fun `entries without any position keep the given order`() {
        val entries = listOf(Entry("first", null), Entry("second", null), Entry("third", null))

        val ordered = entries.nearestFirstChain(Spot(0.0, 0.0), { it.at }) { a, b -> distanceSqr(a, b) }

        assertEquals(listOf("first", "second", "third"), ordered.map { it.id })
    }

    @Test
    fun `a single entry stays alone`() {
        val ordered = listOf(Entry("only", Spot(3.0, 4.0)))
            .nearestFirstChain(Spot(0.0, 0.0), { it.at }) { a, b -> distanceSqr(a, b) }

        assertEquals(listOf("only"), ordered.map { it.id })
    }

    @Test
    fun `the given collection is not reordered`() {
        val entries = listOf(Entry("far", Spot(2.0, 0.0)), Entry("near", Spot(1.0, 0.0)))

        entries.nearestFirstChain(Spot(0.0, 0.0), { it.at }) { a, b -> distanceSqr(a, b) }

        assertEquals(listOf("far", "near"), entries.map { it.id })
    }

    @Test
    fun `empty list stays empty`() {
        val ordered = emptyList<Entry>().nearestFirstChain(Spot(0.0, 0.0), { it.at }) { a, b -> distanceSqr(a, b) }

        assertEquals(emptyList(), ordered)
    }

}
