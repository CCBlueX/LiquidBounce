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

import com.google.gson.JsonParseException
import com.google.gson.JsonParser
import com.google.gson.reflect.TypeToken
import net.ccbluex.liquidbounce.config.gson.interopGson
import net.ccbluex.liquidbounce.config.types.ValueType
import net.ccbluex.liquidbounce.test.MinecraftBootstrap
import net.minecraft.world.item.Item
import net.minecraft.world.item.Items
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class GroupedRegistryListValueTest {

    private enum class Group(override val tag: String, override val icon: Item) : ElementGroup {
        WEAPON("Weapon", Items.IRON_SWORD),
        FISHING_ROD("FishingRod", Items.FISHING_ROD),
    }

    companion object {
        init { MinecraftBootstrap.ensureInitialized() }
    }

    private fun value(entries: MutableCollection<GroupOrElement<Group, Item>>) =
        GroupedRegistryListValue("Slot", entries, ValueType.ITEM, Item::class.java, Group.entries)

    @Test
    fun `the theme gets groups and elements as strings in their order`() {
        val entries = mutableListOf(GroupOrElement.Group(Group.FISHING_ROD), GroupOrElement.Element(Items.BOW))
        val json = interopGson.toJsonTree(value(entries)).asJsonObject

        assertEquals(JsonParser.parseString("""["#fishing_rod", "minecraft:bow"]"""), json["value"])
        assertEquals("REGISTRY_MUTABLE_LIST", json["valueType"].asString)
        assertEquals("item", json["registry"].asString)
        assertEquals(
            JsonParser.parseString(
                """
                [
                    {"value": "#weapon", "name": "Weapon", "icon": "minecraft:iron_sword"},
                    {"value": "#fishing_rod", "name": "FishingRod", "icon": "minecraft:fishing_rod"}
                ]
                """
            ),
            json["groups"],
        )
    }

    @Test
    fun `reads groups and elements and skips a group it does not offer`() {
        val value = value(linkedSetOf())
        value.deserializeFrom(interopGson, JsonParser.parseString("""["minecraft:bow", "#weapon", "#removed"]"""))

        assertEquals(ValueType.REGISTRY_LIST, value.valueType)
        assertEquals(
            listOf(GroupOrElement.Element(Items.BOW), GroupOrElement.Group(Group.WEAPON)),
            value.get().toList(),
        )
    }

    @Test
    fun `the value command takes groups by their key`() {
        val value = value(mutableListOf())
        value.setByString("#fishing_rod,minecraft:bow")

        assertEquals(
            listOf(GroupOrElement.Group(Group.FISHING_ROD), GroupOrElement.Element(Items.BOW)),
            value.get().toList(),
        )
        assertFailsWith<IllegalArgumentException> { value.setByString("#removed") }
    }

    @Test
    fun `a typed field reads groups and elements and rejects an unknown group`() {
        val type = object : TypeToken<List<GroupOrElement<Group, Item>>>() {}.type
        val entries: List<GroupOrElement<Group, Item>> = interopGson.fromJson("""["#weapon", "minecraft:bow"]""", type)

        assertEquals(listOf(GroupOrElement.Group(Group.WEAPON), GroupOrElement.Element(Items.BOW)), entries)
        assertFailsWith<JsonParseException> {
            interopGson.fromJson<List<GroupOrElement<Group, Item>>>("""["#removed"]""", type)
        }
    }
}
