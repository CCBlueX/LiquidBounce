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
package net.ccbluex.liquidbounce.features.module.modules.player.invcleaner

import com.google.gson.JsonParser
import net.ccbluex.liquidbounce.config.gson.interopGson
import net.ccbluex.liquidbounce.features.module.modules.player.invcleaner.InventoryCleanerPreset.Entry
import net.ccbluex.liquidbounce.features.module.modules.player.invcleaner.InventoryCleanerPreset.ItemGroup
import net.ccbluex.liquidbounce.test.MinecraftBootstrap
import net.minecraft.world.item.Items
import kotlin.test.Test
import kotlin.test.assertEquals

class InventoryCleanerPresetTest {

    companion object {
        init {
            MinecraftBootstrap.ensureInitialized()
        }
    }

    @Test
    fun `reads and writes the preset the way the theme sends it`() {
        val json = """
            {
                "hotbar": [
                    [{"type": "GROUP", "group": "SHIELD"}],
                    [{"type": "SINGLE", "item": "minecraft:bow"}, {"type": "GROUP", "group": "AXE"}],
                    [{"type": "IGNORE"}],
                    []
                ],
                "limits": [{"count": 32, "items": [{"type": "SINGLE", "item": "minecraft:egg"}]}]
            }
        """

        val preset = interopGson.fromJson(json, InventoryCleanerPreset::class.java)

        assertEquals(
            listOf(
                listOf(Entry.Group(ItemGroup.SHIELD)),
                listOf(Entry.Single(Items.BOW), Entry.Group(ItemGroup.AXE)),
                listOf(Entry.Ignore),
                emptyList(),
            ),
            preset.hotbar,
        )
        assertEquals(32, preset.limits.single().count)
        assertEquals(listOf(Entry.Single(Items.EGG)), preset.limits.single().items)
        assertEquals(JsonParser.parseString(json), interopGson.toJsonTree(preset))
    }

}
