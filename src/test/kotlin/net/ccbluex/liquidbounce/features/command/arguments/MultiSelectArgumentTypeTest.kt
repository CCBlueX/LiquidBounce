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
package net.ccbluex.liquidbounce.features.command.arguments

import com.mojang.brigadier.StringReader
import com.mojang.brigadier.exceptions.CommandSyntaxException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class MultiSelectArgumentTypeTest {

    private val argument = MultiSelectArgumentType(
        listOf("KillAura", "Scaffold", "Sprint"),
        nameOf = { it },
        predicate = { it != "Sprint" },
    )

    @Test
    fun `a list keeps the names that match`() {
        assertEquals(setOf("KillAura", "Scaffold"), parse("killaura,nope,sprint,scaffold"))
    }

    @Test
    fun `a list without a matching name fails`() {
        assertFailsWith<CommandSyntaxException> { parse("nope,sprint") }
    }

    private fun parse(input: String) = argument.parse(StringReader(input), "modules")

}
