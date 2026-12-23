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
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

class PlayerHistoryTest {

    private val history = PlayerHistory()

    private fun add(vararg players: PlayerTick) = SceneTick(players.asList(), emptyList()).also(history::add)

    @Test
    fun `contiguous ticks end where the player was missing`() {
        repeat(5) { add(playerTick(1, Vec3(it * 0.3, 64.0, 0.0))) }
        add()
        repeat(3) { add(playerTick(1, Vec3(it * 0.3, 64.0, 0.0)), playerTick(2, Vec3.ZERO)) }

        assertEquals(3, history.contiguousTicks(uuid(1)))
        assertEquals(3, history.contiguousTicks(uuid(2)))
        assertEquals(0, history.contiguousTicks(uuid(3)))
    }

    @Test
    fun `a player that left has no contiguous ticks`() {
        repeat(5) { add(playerTick(1, Vec3.ZERO)) }
        add()

        assertEquals(0, history.contiguousTicks(uuid(1)))
    }

    @Test
    fun `a teleport starts over`() {
        repeat(5) { add(playerTick(1, Vec3.ZERO)) }
        repeat(2) { add(playerTick(1, Vec3(2.5, 0.0, 0.0))) }
        assertEquals(7, history.contiguousTicks(uuid(1)))

        repeat(4) { add(playerTick(1, Vec3(5.1, 0.0, 0.0))) }
        assertEquals(4, history.contiguousTicks(uuid(1)))
    }

    @Test
    fun `packet age counts the ticks since a player moved`() {
        assertEquals(0, history.packetAge(uuid(1)))

        add(playerTick(1, Vec3.ZERO))
        repeat(3) {
            add(playerTick(1, Vec3(0.5, 0.0, 0.0)))
            assertEquals(it, history.packetAge(uuid(1)))
        }
        repeat(2) { add(playerTick(1, Vec3(0.5, 0.0, 0.0))) }
        assertEquals(0, history.packetAge(uuid(1)))
    }

    @Test
    fun `only the ticks the network reads are kept`() {
        val scenes = List(PLAYER_TICKS + 9) { add(playerTick(1, Vec3.ZERO)) }

        assertEquals(PLAYER_TICKS, history.ticks.size)
        assertSame(scenes[9], history.ticks.first())
        assertSame(scenes.last(), history.ticks.last())
        assertEquals(PLAYER_TICKS, history.contiguousTicks(uuid(1)))
    }

    @Test
    fun `a player is hovering after 15 ticks in the air at the same height`() {
        repeat(20) { add(playerTick(1, Vec3(0.0, 70.0, 0.0), isOnGround = true)) }
        repeat(14) { add(playerTick(1, Vec3(it * 0.3, 70.0, 0.0))) }
        assertFalse(history.isHovering(uuid(1)))

        add(playerTick(1, Vec3(4.2, 70.0, 0.0)))
        assertTrue(history.isHovering(uuid(1)))
        assertFalse(history.isHovering(uuid(2)))

        add(playerTick(1, Vec3(4.5, 70.0, 0.0), isOnGround = true))
        assertFalse(history.isHovering(uuid(1)))
    }

    @Test
    fun `a jumping player whose landings were not sent is not hovering`() {
        val heights = listOf(0.42, 1.0, 1.25, 1.18, 0.8, 0.12)
        repeat(40) {
            add(playerTick(1, Vec3(it * 0.36, 64.0 + heights[it / 2 % 6], 0.0)))
            assertFalse(history.isHovering(uuid(1)))
        }
    }

    @Test
    fun `a falling player is not hovering`() {
        repeat(20) { add(playerTick(1, Vec3(0.0, 90.0 - it * 0.3, 0.0))) }

        assertFalse(history.isHovering(uuid(1)))
    }

    @Test
    fun `clearing forgets everything`() {
        add(playerTick(1, Vec3.ZERO))
        history.clear()

        assertEquals(emptyList(), history.ticks)
        assertEquals(0, history.contiguousTicks(uuid(1)))
    }
}
