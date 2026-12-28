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

package net.ccbluex.liquidbounce.config.types

import com.google.gson.JsonParser
import net.ccbluex.liquidbounce.config.gson.util.GSON_DEFAULT
import net.ccbluex.liquidbounce.test.MinecraftBootstrap
import kotlin.test.Test
import kotlin.test.assertEquals

class RangedValueTest {

    companion object {
        init { MinecraftBootstrap.ensureInitialized() }
    }

    private fun intValue() = RangedValue(
        name = "Delay",
        defaultValue = 2,
        range = 0..20,
        suffix = "ms",
        valueType = ValueType.INT,
    )

    private fun floatValue() = RangedValue(
        name = "Scale",
        defaultValue = 1.0f,
        range = 0.0f..2.0f,
        suffix = "x",
        valueType = ValueType.FLOAT,
    )

    private fun longValue() = RangedValue(
        name = "Delay",
        defaultValue = 2L,
        range = 0L..20L,
        suffix = "ms",
        valueType = ValueType.INT,
    )

    private fun doubleValue() = RangedValue(
        name = "Scale",
        defaultValue = 1.0,
        range = 0.0..2.0,
        suffix = "x",
        valueType = ValueType.FLOAT,
    )

    private fun intRangeValue() = RangedValue(
        name = "Delay",
        defaultValue = 2..4,
        range = 0..20,
        suffix = "ms",
        valueType = ValueType.INT_RANGE,
    )

    private fun floatRangeValue() = RangedValue(
        name = "Scale",
        defaultValue = 0.5f..1.5f,
        range = 0.0f..2.0f,
        suffix = "x",
        valueType = ValueType.FLOAT_RANGE,
    )

    @Test
    fun `integer values are clamped to both ends of the range`() {
        val value = intValue()

        value.set(-5)
        assertEquals(0, value.get())

        value.set(30)
        assertEquals(20, value.get())

        value.set(10)
        assertEquals(10, value.get())
    }

    @Test
    fun `floating point values are clamped to both ends of the range`() {
        val value = floatValue()

        value.set(-0.5f)
        assertEquals(0.0f, value.get())

        value.set(12.5f)
        assertEquals(2.0f, value.get())

        value.set(1.25f)
        assertEquals(1.25f, value.get())
    }

    @Test
    fun `integer ranges clamp each endpoint independently`() {
        val value = intRangeValue()

        value.set(-5..25)
        assertEquals(0..20, value.get())

        value.set(5..30)
        assertEquals(5..20, value.get())

        value.set(-5..10)
        assertEquals(0..10, value.get())
    }

    @Test
    fun `floating point ranges clamp each endpoint independently`() {
        val value = floatRangeValue()

        value.set(-0.5f..12.5f)
        assertEquals(0.0f..2.0f, value.get())

        value.set(0.25f..12.5f)
        assertEquals(0.25f..2.0f, value.get())

        value.set(-0.5f..1.25f)
        assertEquals(0.0f..1.25f, value.get())
    }

    @Test
    fun `long values are clamped to both ends of the range`() {
        val scalar = longValue()

        scalar.set(-5L)
        assertEquals(0L, scalar.get())

        scalar.set(30L)
        assertEquals(20L, scalar.get())

        val range = RangedValue(
            name = "Delay",
            defaultValue = 2L..4L,
            range = 0L..20L,
            suffix = "ms",
            valueType = ValueType.INT_RANGE,
        )
        range.set(-5L..25L)
        assertEquals(0L..20L, range.get())
    }

    @Test
    fun `double values are clamped to both ends of the range`() {
        val scalar = doubleValue()

        scalar.set(-0.5)
        assertEquals(0.0, scalar.get())

        scalar.set(12.5)
        assertEquals(2.0, scalar.get())

        val range = RangedValue(
            name = "Scale",
            defaultValue = 0.5..1.5,
            range = 0.0..2.0,
            suffix = "x",
            valueType = ValueType.FLOAT_RANGE,
        )
        range.set(-0.5..12.5)
        assertEquals(0.0..2.0, range.get())
    }

    @Test
    fun `changed listeners observe clamped values`() {
        val value = intValue()
        val observed = mutableListOf<Int>()
        value.onChanged { observed += it }

        value.set(30)
        value.set(-5)

        assertEquals(listOf(20, 0), observed)
    }

    @Test
    fun `deserialized scalars are clamped`() {
        val integer = intValue()
        integer.deserializeFrom(GSON_DEFAULT, JsonParser.parseString("30"))
        assertEquals(20, integer.get())

        val floatingPoint = floatValue()
        floatingPoint.deserializeFrom(GSON_DEFAULT, JsonParser.parseString("-0.5"))
        assertEquals(0.0f, floatingPoint.get())
    }

    @Test
    fun `command input is clamped`() {
        val integer = intValue()
        integer.setByString("-5")
        assertEquals(0, integer.get())

        val range = intRangeValue()
        range.setByString("5..30")
        assertEquals(5..20, range.get())
    }
}
