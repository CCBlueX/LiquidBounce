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

import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap
import it.unimi.dsi.fastutil.objects.Reference2IntOpenHashMap
import net.ccbluex.liquidbounce.config.types.list.GroupOrElement.Element
import net.ccbluex.liquidbounce.config.types.list.GroupOrElement.Group
import net.ccbluex.liquidbounce.features.module.modules.player.invcleaner.InventoryCleanerPreset.ItemGroup
import net.ccbluex.liquidbounce.features.module.modules.player.invcleaner.InventoryCleanerPreset.Limit
import net.ccbluex.liquidbounce.features.module.modules.player.invcleaner.items.ItemFacet
import net.ccbluex.liquidbounce.features.module.modules.player.invcleaner.items.PrimitiveItemFacet
import net.ccbluex.liquidbounce.test.MinecraftBootstrap
import net.ccbluex.liquidbounce.utils.inventory.ItemSlot
import net.ccbluex.liquidbounce.utils.inventory.VirtualItemSlot
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

class InventoryCleanerLimitsTest {

    companion object {
        init {
            MinecraftBootstrap.ensureInitialized()
        }
    }

    @Test
    fun `a preset limit replaces the module limit of the same category`() {
        val limits = limits(
            Limit(32, listOf(Group(ItemGroup.ARROWS))),
            moduleLimits = mapOf(ItemType.ARROW.defaultCategory to 96),
        )

        val constraint = limits.getConstraints(facet(ItemType.ARROW.defaultCategory)).single()

        assertEquals(32..Int.MAX_VALUE, constraint.group.acceptableRange)
    }

    @Test
    fun `applies the module limit of a category without a preset limit`() {
        val limits = limits(moduleLimits = mapOf(ItemType.ARROW.defaultCategory to 96))

        val constraint = limits.getConstraints(facet(ItemType.ARROW.defaultCategory)).single()

        assertEquals(96..Int.MAX_VALUE, constraint.group.acceptableRange)
    }

    @Test
    fun `a preset limit on an item replaces the limits of its categories`() {
        val limits = limits(Limit(16, listOf(Element(item))))

        val constraint = limits.getConstraints(facet(itemCategory(item))).single()

        assertEquals(16..Int.MAX_VALUE, constraint.group.acceptableRange)
        assertEquals(emptyList(), limits.getConstraints(facet(ItemType.PEARL.defaultCategory)))
    }

    @Test
    fun `the items of one preset limit are counted together`() {
        val limits = limits(Limit(32, listOf(Element(Items.EGG), Element(Items.SNOWBALL))))

        val egg = limits.getConstraints(facet(itemCategory(Items.EGG))).single()
        val snowball = limits.getConstraints(facet(itemCategory(Items.SNOWBALL))).single()

        assertSame(egg.group, snowball.group)
    }

    @Test
    fun `preset limits are processed in their order and before the others`() {
        val limits = limits(
            Limit(64, listOf(Group(ItemGroup.FOOD))),
            Limit(512, listOf(Group(ItemGroup.BLOCK))),
        )

        val first = limits.getConstraints(facet(ItemType.FOOD.defaultCategory)).single()
        val second = limits.getConstraints(facet(ItemType.BLOCK.defaultCategory)).single()
        val other = limits.getConstraints(facet(ItemType.POTION.defaultCategory)).single()

        assertTrue(first.group.priority < second.group.priority)
        assertTrue(second.group.priority < other.group.priority)
    }

    @Test
    fun `counts the food points a stack provides`() {
        val limits = limits(foodPoints = 64)
        val food = object : ItemFacet(slot) {
            override val providedItemFunctions = listOf(ProvidedFunction(ItemFunction.FOOD, 8))
        }

        val constraint = limits.getConstraints(food).single()

        assertEquals(64..Int.MAX_VALUE, constraint.group.acceptableRange)
        assertEquals(8, constraint.amountAddedByItem)
    }

    private fun limits(
        vararg presetLimits: Limit,
        moduleLimits: Map<ItemCategory, Int> = emptyMap(),
        foodPoints: Int = 1,
    ) = InventoryCleanerLimits(
        presetLimits.toList(),
        Object2IntOpenHashMap(moduleLimits),
        Reference2IntOpenHashMap(mapOf(ItemFunction.FOOD to foodPoints)),
    )

    private fun itemCategory(item: Item) = ItemCategory(ItemType.NONE, ItemSubtype.SpecificItem(item))

    private fun facet(category: ItemCategory): ItemFacet = PrimitiveItemFacet(slot, category)

    private val slot: ItemSlot = VirtualItemSlot(ItemStack.EMPTY, ItemSlot.Type.INVENTORY, 0)

    private val item = slot.itemStack.item

}
