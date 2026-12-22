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

import net.ccbluex.liquidbounce.test.MinecraftBootstrap
import net.ccbluex.liquidbounce.utils.inventory.HotbarItemSlot
import net.ccbluex.liquidbounce.utils.inventory.ItemSlot
import net.minecraft.world.item.Items
import kotlin.test.Test
import kotlin.test.assertEquals

class CleanupPlanPlacementTemplateTest {

    companion object {
        init {
            MinecraftBootstrap.ensureInitialized()
        }
    }

    @Test
    fun `asks for the preferred item of every slot before an alternative`() {
        val sword = ItemType.SWORD.defaultCategory
        val food = ItemType.FOOD.defaultCategory

        val template = template(
            HotbarItemSlot.SLOT_0 to listOf(sword, food),
            HotbarItemSlot.SLOT_1 to listOf(food),
        )

        assertEquals(
            listOf(
                HotbarItemSlot.SLOT_0 to sword,
                HotbarItemSlot.SLOT_1 to food,
                HotbarItemSlot.SLOT_0 to food,
            ),
            template.slotRequests.map { it.slot to it.category },
        )
    }

    @Test
    fun `asks for a specific item before an item group`() {
        val sword = ItemType.SWORD.defaultCategory
        val diamondSword = ItemCategory(ItemType.NONE, ItemSubtype.SpecificItem(Items.DIAMOND_SWORD))

        val template = template(
            HotbarItemSlot.SLOT_0 to listOf(sword),
            HotbarItemSlot.SLOT_1 to listOf(diamondSword),
        )

        assertEquals(
            listOf(
                HotbarItemSlot.SLOT_1 to diamondSword,
                HotbarItemSlot.SLOT_0 to sword,
            ),
            template.slotRequests.map { it.slot to it.category },
        )
    }

    private fun template(vararg slotContent: Pair<ItemSlot, List<ItemCategory>>) = CleanupPlanPlacementTemplate(
        slotContent.toMap(),
        itemAmountConstraintProvider = { emptyList() },
        itemBlacklist = emptySet(),
        forbiddenSlots = emptySet(),
        forbiddenSlotsToFill = emptySet(),
    )

}
