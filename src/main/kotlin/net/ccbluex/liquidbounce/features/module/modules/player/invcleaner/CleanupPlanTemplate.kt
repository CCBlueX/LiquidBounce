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

import net.ccbluex.liquidbounce.utils.inventory.ItemSlot
import net.minecraft.world.item.Item

class CleanupPlanTemplate(
    val slotContentMap: Map<ItemSlot, List<SlotContentPreference>>,
    /**
     * A function which provides constraint groups for each item category and the number which the item counts against
     * the given constraint. More info on how constraints work at [ItemNumberConstraintGroup].
     */
    val itemAmountConstraintProvider: ItemAmountConstraintProvider,
    val restrictions: CleanupPlanRestrictions,
    val itemBlacklist: Set<Item> = emptySet(),
    val keepsUnknownItems: Boolean = true,
) {

    data class SlotContentPreference(
        val itemType: GenericItemType,
        val subtype: ItemSubtype = ItemSubtype.None,
    )

    @JvmInline
    value class CleanupPlanRestrictions(
        private val slotRestrictionMap: Map<ItemSlot, RestrictionType>,
    ) {

        fun getRestrictionFor(slot: ItemSlot): RestrictionType {
            return this.slotRestrictionMap.getOrDefault(slot, RestrictionType.NONE)
        }

        fun getSlotsWithAtLeast(type: RestrictionType): List<ItemSlot> {
            return this.slotRestrictionMap.entries
                .filter { it.value >= type }
                .map { it.key }
        }

        enum class RestrictionType {
            NONE,

            FORBID_REPLACING,

            FORBID_TAMPERING
        }
    }
}
