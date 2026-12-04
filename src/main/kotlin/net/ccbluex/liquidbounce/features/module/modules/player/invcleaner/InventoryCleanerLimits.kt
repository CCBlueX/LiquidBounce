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

import it.unimi.dsi.fastutil.objects.Object2IntMap
import it.unimi.dsi.fastutil.objects.Reference2IntMap
import net.ccbluex.liquidbounce.config.types.InventoryLayout
import net.ccbluex.liquidbounce.features.module.modules.player.invcleaner.ModuleInventoryCleaner.ItemGroup
import net.ccbluex.liquidbounce.features.module.modules.player.invcleaner.items.ItemFacet

class InventoryCleanerLimits(
    presetLimits: List<InventoryLayout.Limit<ItemGroup>>,
    private val desiredItemsPerCategory: Object2IntMap<ItemCategory>,
    private val desiredValuePerFunction: Reference2IntMap<ItemFunction>,
) {
    private val presetGroups = HashMap<ItemCategory, MutableList<ItemNumberConstraintGroup>>()

    init {
        presetLimits.forEachIndexed { index, limit ->
            val group = PresetLimitGroup(limit.count..Int.MAX_VALUE, index)

            for (item in limit.items) {
                presetGroups.getOrPut(item.category, ::ArrayList).add(group)
            }
        }
    }

    fun getConstraints(facet: ItemFacet): List<ItemConstraintInfo> {
        val item = ItemCategory(ItemType.NONE, ItemSubtype.SpecificItem(facet.itemStack.item))
        val groups = this.presetGroups[facet.category]

        return when {
            groups != null -> groups.map { ItemConstraintInfo(it, facet.itemStack.count) }

            facet.category == item || item in this.presetGroups -> emptyList()

            facet.providedItemFunctions.isEmpty() -> {
                val defaultDesiredAmount = if (facet.category.type.oneIsSufficient) 1 else Int.MAX_VALUE
                val desiredAmount = this.desiredItemsPerCategory.getOrDefault(facet.category, defaultDesiredAmount)

                val info = ItemConstraintInfo(
                    group = ItemCategoryConstraintGroup(
                        desiredAmount..Int.MAX_VALUE,
                        Int.MAX_VALUE,
                        facet.category
                    ),
                    amountAddedByItem = facet.itemStack.count
                )

                listOf(info)
            }

            else -> facet.providedItemFunctions.map { (function, amountAdded) ->
                ItemConstraintInfo(
                    group = ItemFunctionCategoryConstraintGroup(
                        desiredValuePerFunction.getOrDefault(function, 1)..Int.MAX_VALUE,
                        Int.MAX_VALUE,
                        function
                    ),
                    amountAddedByItem = amountAdded
                )
            }
        }
    }

    private class PresetLimitGroup(
        acceptableRange: IntRange,
        priority: Int,
    ) : ItemNumberConstraintGroup(acceptableRange, priority) {
        override fun equals(other: Any?): Boolean = this === other

        override fun hashCode(): Int = priority
    }
}
