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

package net.ccbluex.liquidbounce.render

import net.minecraft.client.Minecraft
import net.minecraft.resources.Identifier
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals

class ClientShadersTest {

    private val terrain = Identifier.withDefaultNamespace("core/terrain")

    private val source =
        Minecraft::class.java.getResource("/assets/minecraft/shaders/core/terrain.fsh")!!.readText()

    @Test
    fun `terrain fog keeps the opacity of the fog color`() {
        assertContains(
            source.withTerrainFogOpacity(terrain),
            "float fogValue = max(environmentalValue, renderDistanceValue) * FogColor.a;",
        )
    }

    @Test
    fun `other shaders stay as they are`() {
        assertEquals(source, source.withTerrainFogOpacity(Identifier.withDefaultNamespace("core/entity")))
    }
}
