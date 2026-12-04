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

import net.ccbluex.liquidbounce.features.module.modules.player.invcleaner.items.MiningToolItemFacet
import net.minecraft.world.item.Item
import net.minecraft.world.item.Items

data class InventoryCleanerPreset(
    val hotbar: List<List<Entry>> = emptyList(),
    val limits: List<Limit> = emptyList(),
) {
    data class Limit(val count: Int = 0, val items: List<Entry> = emptyList())

    sealed interface Entry {
        val category: ItemCategory?

        data class Single(val item: Item) : Entry {
            override val category: ItemCategory
                get() = when (item) {
                    Items.BOW -> ItemType.BOW.defaultCategory
                    Items.CROSSBOW -> ItemType.CROSSBOW.defaultCategory
                    else -> ItemCategory(ItemType.NONE, ItemSubtype.SpecificItem(item))
                }
        }

        data class Group(val group: ItemGroup) : Entry {
            override val category: ItemCategory
                get() = group.category
        }

        data object Ignore : Entry {
            override val category: ItemCategory?
                get() = null
        }
    }

    enum class ItemGroup(val category: ItemCategory) {
        ARROWS(ItemType.ARROW.defaultCategory),
        SWORD(ItemType.SWORD.defaultCategory),
        WEAPON(ItemType.WEAPON.defaultCategory),
        KNOCKBACK(ItemType.KNOCKBACK.defaultCategory),
        AXE(ItemCategory(ItemType.TOOL, ItemSubtype.ToolTypes(MiningToolItemFacet.MASK_AXE))),
        HOE(ItemCategory(ItemType.TOOL, ItemSubtype.ToolTypes(MiningToolItemFacet.MASK_HOE))),
        SHOVEL(ItemCategory(ItemType.TOOL, ItemSubtype.ToolTypes(MiningToolItemFacet.MASK_SHOVEL))),
        PICKAXE(ItemCategory(ItemType.TOOL, ItemSubtype.ToolTypes(MiningToolItemFacet.MASK_PICKAXE))),
        FOOD(ItemType.FOOD.defaultCategory),
        POTION(ItemType.POTION.defaultCategory),
        BLOCK(ItemType.BLOCK.defaultCategory),
        THROWABLE(ItemType.THROWABLE.defaultCategory),
        SPEAR(ItemType.SPEAR.defaultCategory),
        MACE(ItemType.MACE.defaultCategory),
        SHIELD(ItemType.SHIELD.defaultCategory),
        ROD(ItemType.ROD.defaultCategory),
    }
}
