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
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap
import net.ccbluex.liquidbounce.features.module.modules.player.invcleaner.items.ItemFacet
import net.ccbluex.liquidbounce.utils.inventory.ItemSlot
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import java.util.Comparator.comparingInt

class CleanupPlanGenerator(
    private val template: CleanupPlanPlacementTemplate,
    availableItems: List<ItemSlot>,
) {
    private val availableItems = availableItems.filterNot {
        it.itemStack.item in template.itemBlacklist
    }

    private val usefulItems = HashSet<ItemSlot>()

    private val currentLimit = Object2IntOpenHashMap<ItemNumberConstraintGroup>()

    fun generatePlan(): InventoryCleanupPlan {
        val categorizer = ItemCategorization(availableItems)

        // Contains all facets that the available items represent. i.e. if we have an axe in slot 5, this would be
        // (Axe(Slot 5), Weapon(Slot 5)) since the axe can also function as a weapon.
        val itemFacets = availableItems.flatMap { categorizer.getItemFacets(it) }

        val hotbarSwaps = fillHotbarSlots(itemFacets)

        keepDesiredItems(itemFacets)

        // Keep items that should be kept
        itemFacets.filter(ItemFacet::shouldKeep).forEach { this.usefulItems.add(it.itemSlot) }

        // We aren't allowed to touch those, so we just consider them as useful.
        usefulItems.addAll(this.template.forbiddenSlots)

        return InventoryCleanupPlan(
            usefulItems = usefulItems,
            swaps = hotbarSwaps,
            mergeableItems = groupItemsByType(),
        )
    }

    private fun fillHotbarSlots(itemFacets: List<ItemFacet>): MutableList<InventorySwap> {
        // Use a descending sort order so that we can fill the slots with the best items first.
        val facetsByCategory = itemFacets
            .filterNot { it.itemSlot in template.forbiddenSlots }
            .groupBy { it.category }
            .mapValues { (_, facets) -> facets.sortedDescending() }

        val swaps = ArrayList<InventorySwap>()
        val filledSlots = HashSet(template.forbiddenSlotsToFill)
        val alreadyAllocatedItems = HashSet<ItemSlot>()

        for (request in template.slotRequests) {
            if (request.slot in filledSlots) {
                continue
            }

            val bestItem = facetsByCategory[request.category]
                ?.firstOrNull { it.itemSlot !in alreadyAllocatedItems }
                ?.itemSlot
                ?: continue

            // We don't need to move around equivalent items
            val areStacksSame = request.slot !in alreadyAllocatedItems &&
                ItemStack.matches(bestItem.itemStack, request.slot.itemStack)
            val filledInItem = if (areStacksSame) request.slot else bestItem

            filledSlots.add(request.slot)
            alreadyAllocatedItems.add(filledInItem)
            usefulItems.add(filledInItem)

            if (filledInItem != request.slot) {
                swaps.add(InventorySwap(filledInItem, request.slot, request.category.type.allocationPriority))
            }
        }

        return swaps
    }

    private fun keepDesiredItems(itemFacets: List<ItemFacet>) {
        val facetsGroupedByType = itemFacets
            .groupBy { it.category }
            .values
            .sortedBy { facets ->
                template.itemAmountConstraintProvider(facets.first()).minOfOrNull { it.group.priority } ?: Int.MAX_VALUE
            }

        for (facet in facetsGroupedByType.flatMap { it.sortedDescending() }) {
            val constraints = this.template.itemAmountConstraintProvider(facet)

            if (isDesired(constraints)) {
                for (constraintInfo in constraints) {
                    this.currentLimit.addTo(constraintInfo.group, constraintInfo.amountAddedByItem)
                }

                usefulItems.add(facet.itemSlot)
            }
        }
    }

    private fun isDesired(constraints: List<ItemConstraintInfo>): Boolean {
        for (constraintInfo in constraints.sortedBy { it.group.priority }) {
            val currentCount = this.currentLimit.getOrDefault(constraintInfo.group, 0)
            val projectedCount = currentCount + constraintInfo.amountAddedByItem

            // Evaluate the post-addition state so a single accepted stack cannot push the plan
            // beyond the configured maximum for this constraint group.
            if (projectedCount > constraintInfo.group.acceptableRange.last) {
                return false
            } else if (currentCount < constraintInfo.group.acceptableRange.first) {
                return true
            }
        }

        return false
    }

    private fun groupItemsByType(): MutableMap<ItemAndComponents, MutableList<ItemSlot>> {
        val itemsByType = Object2ObjectOpenHashMap<ItemAndComponents, MutableList<ItemSlot>>()

        for (availableSlot in this.availableItems) {
            val stack = availableSlot.itemStack

            if (stack.isEmpty) {
                continue
            }
            if (!stack.isStackable || stack.count >= stack.maxStackSize) {
                continue
            }

            val itemType = ItemAndComponents(stack)
            val stacksOfType = itemsByType.computeIfAbsent(itemType) { mutableListOf() }

            stacksOfType.add(availableSlot)
        }

        return itemsByType
    }
}

class CleanupPlanPlacementTemplate(
    /**
     * Contains requests for each slot, the preferred one first (e.g. Slot 1 -> SWORD, Slot 8 -> BLOCK, etc.)
     */
    val slotContentMap: Map<out ItemSlot, List<ItemCategory>>,
    /**
     * A function which provides constraint groups for each item category and the number which the item counts against
     * the given constraint. More info on how constraints work at [ItemNumberConstraintGroup].
     */
    val itemAmountConstraintProvider: (ItemFacet) -> List<ItemConstraintInfo>,
    val itemBlacklist: Set<Item>,
    val forbiddenSlots: Set<ItemSlot>,
    val forbiddenSlotsToFill: Set<ItemSlot>
) {
    val slotRequests: List<SlotRequest> = slotContentMap
        .flatMap { (slot, categories) -> categories.mapIndexed { rank, category -> SlotRequest(slot, rank, category) } }
        .sortedWith(requestOrder)

    class SlotRequest(val slot: ItemSlot, val rank: Int, val category: ItemCategory)

    companion {
        private val requestOrder = comparingInt<SlotRequest> { it.rank }
            .thenByDescending { it.category.subtype is ItemSubtype.SpecificItem }
            .thenByDescending { it.category.type.allocationPriority }
    }
}
