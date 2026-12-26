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

import com.google.gson.JsonParser
import net.ccbluex.liquidbounce.config.types.group.ModeValueGroup
import net.ccbluex.liquidbounce.config.types.group.ValueGroup
import net.ccbluex.liquidbounce.test.MinecraftBootstrap
import kotlin.test.Test
import kotlin.test.assertEquals

class ClickerMigrationTest {

    companion object {
        init {
            MinecraftBootstrap.ensureInitialized()
        }
    }

    private val cps = """{"name":"CPS","value":{"from":8,"to":10}}"""

    private fun config(vararg values: String) =
        JsonParser.parseString("""{"name":"Clicker","value":[${values.joinToString()}]}""").asJsonObject

    private fun technique(vararg values: String): ModeValueGroup<ClickTechnique> =
        ValueGroup("Clicker").modes(null, "Technique", { 0 }) {
            arrayOf(
                ClickTechnique(it, "Human", HumanClickTiming(), 30),
                ClickTechnique(it, "Constant", ConstantClickTiming, 30),
                ClickTechnique(it, "Butterfly", ConstantClickTiming),
            )
        }.apply { migrateFrom(config(*values)) }

    @Test
    fun `an old technique keeps its name and its cps`() {
        for (name in listOf("Human", "Constant")) {
            val technique = technique("""{"name":"Technique","value":"$name"}""", cps)
            assertEquals(name, technique.activeMode.name)
            assertEquals(listOf(8..10, 8..10, null), technique.modes.map { it.cps?.get() })
        }
    }

    @Test
    fun `a click pattern becomes Human`() {
        assertEquals("Human", technique("""{"name":"Technique","value":"Butterfly"}""", cps).activeMode.name)
    }

    @Test
    fun `a cps saved without a technique is kept`() {
        val technique = technique(cps)
        assertEquals("Human", technique.activeMode.name)
        assertEquals(8..10, technique.activeMode.cps?.get())
    }

    @Test
    fun `only the old values are taken out of a config`() {
        val rest = """{"name":"MaxPerTick","value":3}"""
        val old = config("""{"name":"Technique","value":"Constant"}""", cps, rest)
        technique().migrateFrom(old)
        assertEquals(config(rest), old)

        val new = """{"name":"Technique","active":"Constant","choices":{}}"""
        val current = config(new, rest)
        technique().migrateFrom(current)
        assertEquals(config(new, rest), current)
    }

}
