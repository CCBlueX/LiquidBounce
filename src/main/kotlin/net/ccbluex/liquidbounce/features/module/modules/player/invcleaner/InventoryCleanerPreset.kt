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

import net.ccbluex.liquidbounce.config.gson.stategies.Exclude
import net.ccbluex.liquidbounce.config.types.Value
import net.ccbluex.liquidbounce.config.types.ValueType
import net.ccbluex.liquidbounce.config.types.list.ElementGroup
import net.ccbluex.liquidbounce.config.types.list.GroupOrElement
import net.ccbluex.liquidbounce.config.types.list.GroupedRegistryListValue
import net.ccbluex.liquidbounce.features.module.modules.player.invcleaner.InventoryCleanerPreset.ItemGroup
import net.ccbluex.liquidbounce.features.module.modules.player.invcleaner.items.MiningToolItemFacet
import net.minecraft.world.item.Item
import net.minecraft.world.item.Items

data class InventoryCleanerPreset(
    val hotbar: List<Slot> = emptyList(),
    val limits: List<Limit> = emptyList(),
) {
    data class Slot(val items: List<GroupOrElement<ItemGroup, Item>> = emptyList(), val ignored: Boolean = false)

    data class Limit(val count: Int = 0, val items: List<GroupOrElement<ItemGroup, Item>> = emptyList())

    enum class ItemGroup(override val tag: String, override val icon: Item, val category: ItemCategory) :
        ElementGroup {
        WEAPON("Weapon", Items.NETHERITE_SWORD, ItemType.WEAPON.defaultCategory),
        SWORD("Sword", Items.IRON_SWORD, ItemType.SWORD.defaultCategory),
        KNOCKBACK("Knockback", Items.STICK, ItemType.KNOCKBACK.defaultCategory),
        SPEAR("Spear", Items.IRON_SPEAR, ItemType.SPEAR.defaultCategory),
        MACE("Mace", Items.MACE, ItemType.MACE.defaultCategory),
        SHIELD("Shield", Items.SHIELD, ItemType.SHIELD.defaultCategory),
        ROD("FishingRod", Items.FISHING_ROD, ItemType.ROD.defaultCategory),
        FOOD("Food", Items.APPLE, ItemType.FOOD.defaultCategory),
        BLOCK("Blocks", Items.STONE_BRICKS, ItemType.BLOCK.defaultCategory),
        AXE("Axe", Items.IRON_AXE, toolCategory(MiningToolItemFacet.MASK_AXE)),
        PICKAXE("Pickaxe", Items.IRON_PICKAXE, toolCategory(MiningToolItemFacet.MASK_PICKAXE)),
        SHOVEL("Shovel", Items.IRON_SHOVEL, toolCategory(MiningToolItemFacet.MASK_SHOVEL)),
        HOE("Hoe", Items.IRON_HOE, toolCategory(MiningToolItemFacet.MASK_HOE)),
        POTION("Potions", Items.SPLASH_POTION, ItemType.POTION.defaultCategory),
        THROWABLE("Throwables", Items.EGG, ItemType.THROWABLE.defaultCategory),
        ARROWS("Arrows", Items.ARROW, ItemType.ARROW.defaultCategory),
    }
}

class InventoryCleanerPresetValue(preset: InventoryCleanerPreset) : Value<InventoryCleanerPreset>(
    "InventoryPreset",
    defaultValue = preset,
    valueType = ValueType.INVENTORY_PRESET,
) {
    @Exclude
    val groups = ItemGroup.entries.map { GroupedRegistryListValue.Choice(it) }
}

val GroupOrElement<ItemGroup, Item>.category: ItemCategory
    get() = when (this) {
        is GroupOrElement.Group -> group.category
        is GroupOrElement.Element -> when (element) {
            Items.BOW -> ItemType.BOW.defaultCategory
            Items.CROSSBOW -> ItemType.CROSSBOW.defaultCategory
            else -> ItemCategory(ItemType.NONE, ItemSubtype.SpecificItem(element))
        }
    }

private fun toolCategory(mask: Int) = ItemCategory(ItemType.TOOL, ItemSubtype.ToolTypes(mask))
