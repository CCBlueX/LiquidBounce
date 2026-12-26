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
import net.ccbluex.liquidbounce.config.gson.interopGson
import net.ccbluex.liquidbounce.config.types.InventoryLayout.Limit
import net.ccbluex.liquidbounce.config.types.InventoryLayout.Slot
import net.ccbluex.liquidbounce.config.types.list.ElementGroup
import net.ccbluex.liquidbounce.config.types.list.GroupOrElement.Element
import net.ccbluex.liquidbounce.config.types.list.GroupOrElement.Group
import net.ccbluex.liquidbounce.test.MinecraftBootstrap
import net.minecraft.world.item.Item
import net.minecraft.world.item.Items
import kotlin.test.Test
import kotlin.test.assertEquals

class InventoryLayoutValueTest {

    private enum class Kit(override val tag: String, override val icon: Item) : ElementGroup {
        WEAPON("Weapon", Items.NETHERITE_SWORD),
        FISHING_ROD("FishingRod", Items.FISHING_ROD),
    }

    companion object {
        init {
            MinecraftBootstrap.ensureInitialized()
        }
    }

    @Test
    fun `reads and writes the layout the way the theme sends it`() {
        val json = JsonParser.parseString(
            """
            {
                "hotbar": [
                    {"items": ["#weapon"], "ignored": false},
                    {"items": ["minecraft:bow", "#fishing_rod"], "ignored": false},
                    {"items": [], "ignored": true}
                ],
                "limits": [{"count": 32, "items": ["minecraft:egg", "#fishing_rod"]}]
            }
            """
        )
        val value = InventoryLayoutValue("Layout", InventoryLayout<Kit>(), Kit::class.java)

        value.deserializeFrom(interopGson, json)

        assertEquals(
            InventoryLayout(
                listOf(
                    Slot(listOf(Group(Kit.WEAPON))),
                    Slot(listOf(Element(Items.BOW), Group(Kit.FISHING_ROD))),
                    Slot(ignored = true),
                ),
                listOf(Limit(32, listOf(Element(Items.EGG), Group(Kit.FISHING_ROD)))),
            ),
            value.get(),
        )
        assertEquals(json, interopGson.toJsonTree(value.get()))
    }

    @Test
    fun `the theme gets the groups with the setting`() {
        val json = interopGson.toJsonTree(InventoryLayoutValue("Layout", InventoryLayout<Kit>(), Kit::class.java))

        assertEquals("INVENTORY_LAYOUT", json.asJsonObject["valueType"].asString)
        assertEquals(
            JsonParser.parseString(
                """
                [
                    {"value": "#weapon", "name": "Weapon", "icon": "minecraft:netherite_sword"},
                    {"value": "#fishing_rod", "name": "FishingRod", "icon": "minecraft:fishing_rod"}
                ]
                """
            ),
            json.asJsonObject["groups"],
        )
    }

}
