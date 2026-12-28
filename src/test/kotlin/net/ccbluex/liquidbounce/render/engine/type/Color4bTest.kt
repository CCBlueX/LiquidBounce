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

package net.ccbluex.liquidbounce.render.engine.type

import net.minecraft.util.ARGB
import net.minecraft.util.CommonColors
import net.minecraft.world.item.DyeColor
import kotlin.test.assertEquals
import kotlin.test.Test
import kotlin.test.assertFailsWith

class Color4bTest {

    @Test
    fun `fromHex with RGB format`() {
        val color = Color4b.fromHex("FF0080")
        assertEquals(255, color.r)
        assertEquals(0, color.g)
        assertEquals(128, color.b)
        assertEquals(255, color.a)
    }

    @Test
    fun `fromHex with RGB format including hash`() {
        val color = Color4b.fromHex("#FF0080")
        assertEquals(255, color.r)
        assertEquals(0, color.g)
        assertEquals(128, color.b)
        assertEquals(255, color.a)
    }

    @Test
    fun `fromHex with ARGB format`() {
        val color = Color4b.fromHex("80FF0080")
        assertEquals(128, color.a)
        assertEquals(255, color.r)
        assertEquals(0, color.g)
        assertEquals(128, color.b)
    }

    @Test
    fun `fromHex with ARGB format including hash`() {
        val color = Color4b.fromHex("#80FF0080")
        assertEquals(128, color.a)
        assertEquals(255, color.r)
        assertEquals(0, color.g)
        assertEquals(128, color.b)
    }

    @Test
    fun `fromHex with invalid format`() {
        assertFailsWith<IllegalArgumentException> {
            Color4b.fromHex("FF00")
        }
    }

    @Test
    fun `toClosestDyeColor should return exact texture diffuse color match`() {
        val color = Color4b(CommonColors.TEXTURE_TINT_COLORS.pick(DyeColor.BLUE))

        val closest = color.toClosestDyeColor { CommonColors.TEXTURE_TINT_COLORS.pick(it) }

        assertEquals(DyeColor.BLUE, closest)
    }

    @Test
    fun `toClosestDyeColor should pick nearest texture diffuse color`() {
        val blue = CommonColors.TEXTURE_TINT_COLORS.pick(DyeColor.BLUE)
        val color = Color4b(
            ARGB.red(blue) + 1,
            ARGB.green(blue) + 1,
            ARGB.blue(blue) + 1
        )

        val closest = color.toClosestDyeColor { CommonColors.TEXTURE_TINT_COLORS.pick(it) }

        assertEquals(DyeColor.BLUE, closest)
    }

    @Test
    fun `toClosestDyeColor should ignore alpha channel of source color`() {
        val textureDiffuse = CommonColors.TEXTURE_TINT_COLORS.pick(DyeColor.LIME)
        val color = Color4b(
            ARGB.red(textureDiffuse),
            ARGB.green(textureDiffuse),
            ARGB.blue(textureDiffuse),
            0
        )

        val closest = color.toClosestDyeColor { CommonColors.TEXTURE_TINT_COLORS.pick(it) }

        assertEquals(DyeColor.LIME, closest)
    }

}
