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
import net.ccbluex.liquidbounce.config.types.list.GroupOrElement.Element
import net.ccbluex.liquidbounce.config.types.list.GroupOrElement.Group
import net.ccbluex.liquidbounce.features.module.modules.player.invcleaner.InventoryCleanerPreset.ItemGroup
import net.ccbluex.liquidbounce.features.module.modules.player.invcleaner.InventoryCleanerPreset.Limit
import net.ccbluex.liquidbounce.features.module.modules.player.invcleaner.InventoryCleanerPreset.Slot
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
                    {"items": ["#shield"], "ignored": false},
                    {"items": ["minecraft:bow", "#axe"], "ignored": false},
                    {"items": [], "ignored": true}
                ],
                "limits": [{"count": 32, "items": ["minecraft:egg", "#fishing_rod"]}]
            }
        """

        val preset = interopGson.fromJson(json, InventoryCleanerPreset::class.java)

        assertEquals(
            listOf(
                Slot(listOf(Group(ItemGroup.SHIELD))),
                Slot(listOf(Element(Items.BOW), Group(ItemGroup.AXE))),
                Slot(ignored = true),
            ),
            preset.hotbar,
        )
        assertEquals(listOf(Limit(32, listOf(Element(Items.EGG), Group(ItemGroup.ROD)))), preset.limits)
        assertEquals(JsonParser.parseString(json), interopGson.toJsonTree(preset))
    }

    @Test
    fun `the theme gets the item groups with the setting`() {
        val json = interopGson.toJsonTree(InventoryCleanerPresetValue(InventoryCleanerPreset())).asJsonObject

        assertEquals(
            JsonParser.parseString("""{"value": "#weapon", "name": "Weapon", "icon": "minecraft:netherite_sword"}"""),
            json["groups"].asJsonArray.first(),
        )
        assertEquals(ItemGroup.entries.size, json["groups"].asJsonArray.size())
    }

}
