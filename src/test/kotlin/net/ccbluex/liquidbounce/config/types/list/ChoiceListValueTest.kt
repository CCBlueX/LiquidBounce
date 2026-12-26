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
package net.ccbluex.liquidbounce.config.types.list

import net.ccbluex.liquidbounce.test.MinecraftBootstrap
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertSame

class ChoiceListValueTest {

    private class Choice(override val tag: String) : Tagged

    companion object {
        init { MinecraftBootstrap.ensureInitialized() }
    }

    private val first = Choice("First")

    private val choices = linkedSetOf(first)

    private val value = ChoiceListValue("Choice", defaultValue = first, choices = choices)

    @Test
    fun `a choice added after creation can be selected`() {
        val second = Choice("Second").also(choices::add)

        value.setByString("second")

        assertSame(second, value.get())
    }

    @Test
    fun `an unknown choice is rejected`() {
        assertFailsWith<IllegalArgumentException> { value.setByString("Third") }

        assertSame(first, value.get())
    }

}
