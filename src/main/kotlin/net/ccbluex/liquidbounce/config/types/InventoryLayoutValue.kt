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

import com.google.gson.Gson
import com.google.gson.JsonElement
import com.google.gson.reflect.TypeToken
import net.ccbluex.liquidbounce.config.gson.stategies.Exclude
import net.ccbluex.liquidbounce.config.gson.stategies.ProtocolExclude
import net.ccbluex.liquidbounce.config.types.list.ElementGroup
import net.ccbluex.liquidbounce.config.types.list.GroupOrElement
import net.ccbluex.liquidbounce.config.types.list.GroupedRegistryListValue
import net.minecraft.world.item.Item

data class InventoryLayout<out G : ElementGroup>(
    val hotbar: List<Slot<G>> = emptyList(),
    val limits: List<Limit<G>> = emptyList(),
) {
    data class Slot<out G : ElementGroup>(
        val items: List<GroupOrElement<G, Item>> = emptyList(),
        val ignored: Boolean = false,
    )

    data class Limit<out G : ElementGroup>(val count: Int = 0, val items: List<GroupOrElement<G, Item>> = emptyList())
}

class InventoryLayoutValue<G>(
    name: String,
    value: InventoryLayout<G>,
    @Exclude @ProtocolExclude private val groupType: Class<G>,
) : Value<InventoryLayout<G>>(
    name,
    defaultValue = value,
    valueType = ValueType.INVENTORY_LAYOUT,
) where G : Enum<G>, G : ElementGroup {

    @Exclude
    val groups = groupType.enumConstants.map(GroupedRegistryListValue::Choice)

    override fun deserializeFrom(gson: Gson, element: JsonElement) {
        set(gson.fromJson(element, TypeToken.getParameterized(InventoryLayout::class.java, groupType).type))
    }

}
