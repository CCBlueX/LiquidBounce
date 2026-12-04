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

package net.ccbluex.liquidbounce.utils.entity

import org.junit.jupiter.api.Test
import java.util.TreeSet
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class EntitySelectorValueGroupTest {

    @Test
    fun `allow all accepts any player`() {
        assertTrue(matchesPlayer(EntitySelectorValueGroup.PlayerMode.ALLOW_ALL, "Player", false, emptySet()))
    }

    @Test
    fun `whitelist matches names case insensitively`() {
        val names = TreeSet(String.CASE_INSENSITIVE_ORDER).apply { add("ExamplePlayer") }

        assertTrue(matchesPlayer(EntitySelectorValueGroup.PlayerMode.WHITELIST, "exampleplayer", false, names))
        assertFalse(matchesPlayer(EntitySelectorValueGroup.PlayerMode.WHITELIST, "OtherPlayer", true, names))
    }

    @Test
    fun `blacklist rejects matching names case insensitively`() {
        val names = TreeSet(String.CASE_INSENSITIVE_ORDER).apply { add("ExamplePlayer") }

        assertFalse(matchesPlayer(EntitySelectorValueGroup.PlayerMode.BLACKLIST, "EXAMPLEPLAYER", false, names))
        assertTrue(matchesPlayer(EntitySelectorValueGroup.PlayerMode.BLACKLIST, "OtherPlayer", false, names))
    }

    @Test
    fun `friend modes use relationship status`() {
        assertTrue(matchesPlayer(EntitySelectorValueGroup.PlayerMode.FRIENDS_ONLY, "Player", true, emptySet()))
        assertFalse(matchesPlayer(EntitySelectorValueGroup.PlayerMode.FRIENDS_ONLY, "Player", false, emptySet()))
        assertTrue(matchesPlayer(EntitySelectorValueGroup.PlayerMode.NON_FRIENDS_ONLY, "Player", false, emptySet()))
        assertFalse(matchesPlayer(EntitySelectorValueGroup.PlayerMode.NON_FRIENDS_ONLY, "Player", true, emptySet()))
    }
}
