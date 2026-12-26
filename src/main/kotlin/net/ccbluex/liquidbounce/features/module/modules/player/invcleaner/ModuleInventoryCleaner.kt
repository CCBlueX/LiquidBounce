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

import net.ccbluex.fastutil.enumMapOf
import net.ccbluex.fastutil.objectIntHashMapOf
import net.ccbluex.fastutil.referenceIntArrayMapOf
import net.ccbluex.liquidbounce.config.types.InventoryLayout
import net.ccbluex.liquidbounce.config.types.InventoryLayout.Slot
import net.ccbluex.liquidbounce.config.types.list.ElementGroup
import net.ccbluex.liquidbounce.config.types.list.GroupOrElement
import net.ccbluex.liquidbounce.config.types.list.GroupOrElement.Element
import net.ccbluex.liquidbounce.config.types.list.GroupOrElement.Group
import net.ccbluex.liquidbounce.config.types.list.Tagged
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.features.module.modules.player.invcleaner.ModuleInventoryCleaner.ItemGroup
import net.ccbluex.liquidbounce.features.module.modules.player.invcleaner.items.MiningToolItemFacet
import net.ccbluex.liquidbounce.features.module.modules.player.offhand.ModuleOffhand
import net.ccbluex.liquidbounce.utils.collection.itemSortedSetOf
import net.ccbluex.liquidbounce.utils.inventory.ArmorItemSlot
import net.ccbluex.liquidbounce.utils.inventory.HotbarItemSlot
import net.ccbluex.liquidbounce.utils.inventory.InventoryAction
import net.ccbluex.liquidbounce.utils.inventory.InventoryManager
import net.ccbluex.liquidbounce.utils.inventory.ItemSlot
import net.ccbluex.liquidbounce.utils.inventory.PlayerInventoryConstraints
import net.ccbluex.liquidbounce.utils.inventory.Slots
import net.ccbluex.liquidbounce.utils.inventory.findNonEmptySlotsInInventory
import net.ccbluex.liquidbounce.utils.inventory.inventoryPlan
import net.ccbluex.liquidbounce.utils.item.canMerge
import net.ccbluex.liquidbounce.utils.kotlin.Priority
import net.minecraft.world.item.ArrowItem
import net.minecraft.world.item.Item
import net.minecraft.world.item.Items
import net.minecraft.world.level.material.Fluids

/**
 * InventoryCleaner module
 *
 * Automatically throws away useless items and sorts them.
 */
object ModuleInventoryCleaner : ClientModule(
    "InventoryCleaner", ModuleCategories.PLAYER,
    aliases = listOf("InventoryManager")
) {

    private val inventoryConstraints = tree(PlayerInventoryConstraints())

    private val layout by inventoryLayout(
        "Layout",
        InventoryLayout(
            listOf(
                Slot(listOf(Group(ItemGroup.SHIELD))),
                Slot(listOf(Group(ItemGroup.SWORD), Group(ItemGroup.WEAPON))),
                Slot(listOf(Group(ItemGroup.ROD), Group(ItemGroup.AXE))),
                Slot(listOf(Element(Items.BOW), Element(Items.CROSSBOW))),
                Slot(listOf(Element(Items.GOLDEN_APPLE), Element(Items.ENCHANTED_GOLDEN_APPLE))),
                Slot(listOf(Group(ItemGroup.POTION), Element(Items.WATER_BUCKET))),
                Slot(listOf(Element(Items.ENDER_PEARL), Group(ItemGroup.THROWABLE))),
                Slot(listOf(Group(ItemGroup.BLOCK), Group(ItemGroup.POTION))),
                Slot(listOf(Group(ItemGroup.BLOCK))),
                Slot(listOf(Group(ItemGroup.FOOD))),
            ),
        ),
    )

    private val order by enumChoice("Order", Order.VALUE)

    private enum class Order(override val tag: String) : Tagged {
        /** What matters most first, a better sword before blocks. */
        VALUE("Value"),

        /** Whatever is closest to the cursor first. */
        DISTANCE("Distance"),
    }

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

    private val maxBlocks by int("MaximumBlocks", 128, 0..2500)
    private val maxArrows by int("MaximumArrows", 32, 0..2500)
    private val maxThrowables by int("MaximumThrowables", 16, 0..600)
    private val maxFoods by int("MaximumFoodPoints", 64, 0..2000)
    private val maxWaterBuckets by int("MaximumWaterBuckets", 1, 0..16)
    private val maxLavaBuckets by int("MaximumLavaBuckets", 1, 0..16)
    private val maxMilkBuckets by int("MaximumMilkBuckets", 2, 0..16)
    private val maxTotems by int("MaximumTotems", 37, 0..37)

    private val itemsBlackList by items("ItemsBlacklist", itemSortedSetOf())
    private val throwUnknownItems by boolean("ThrowUnknownItems", false)

    private fun buildSlotTargetMap(): Map<HotbarItemSlot, Slot<ItemGroup>> =
        HotbarItemSlot.entries.zip(layout.hotbar).filter { (slot, _) -> slot.canBeSwapTarget }.toMap(enumMapOf())

    val cleanupTemplateFromSettings: CleanupPlanPlacementTemplate
        get() {
            val slotTargets = buildSlotTargetMap()
            val blockedSlots = if (InventoryManager.hasServerLockedItems) {
                findNonEmptySlotsInInventory().filter { InventoryManager.isServerLocked(it.itemStack) }
            } else {
                emptyList()
            }

            val forbiddenSlots = buildSet<ItemSlot> {
                for ((slot, target) in slotTargets) {
                    if (target.ignored) this += slot
                }

                // Disallow tampering with armor slots since auto armor already handles them
                this += ArmorItemSlot.entries

                if (ModuleOffhand.isOperating()) {
                    // Disallow tampering with off-hand slot when AutoTotem is active
                    this.add(HotbarItemSlot.OFFHAND)
                }

                this += blockedSlots
            }

            val forbiddenSlotsToFill = buildSet<ItemSlot> {
                // Disallow tampering with off-hand slot when AutoTotem is active
                if (ModuleOffhand.isOperating()) this += HotbarItemSlot.OFFHAND

                this += blockedSlots
            }

            val constraintProvider = InventoryCleanerLimits(
                presetLimits = layout.limits,
                desiredItemsPerCategory = objectIntHashMapOf(
                    ItemType.BLOCK.defaultCategory, maxBlocks,
                    ItemType.THROWABLE.defaultCategory, maxThrowables,
                    ItemType.ARROW.defaultCategory, maxArrows,
                    ItemCategory(ItemType.BUCKET, ItemSubtype.BucketFluid(Fluids.WATER)), maxWaterBuckets,
                    ItemCategory(ItemType.BUCKET, ItemSubtype.BucketFluid(Fluids.LAVA)), maxLavaBuckets,
                    ItemCategory(ItemType.BUCKET, ItemSubtype.MilkBucket), maxMilkBuckets,
                    ItemType.TOTEM.defaultCategory, maxTotems,
                    ItemType.JUNK.defaultCategory, 0,
                    ItemType.NONE.defaultCategory, if (throwUnknownItems) 0 else Int.MAX_VALUE,
                ),
                desiredValuePerFunction = referenceIntArrayMapOf(
                    ItemFunction.FOOD, maxFoods,
                    ItemFunction.WEAPON_LIKE, 1,
                )
            )

            return CleanupPlanPlacementTemplate(
                slotTargets.mapValuesTo(enumMapOf()) { (_, target) ->
                    if (target.ignored) emptyList() else target.items.map { it.category }
                },
                itemAmountConstraintProvider = constraintProvider::getConstraints,
                itemBlacklist = itemsBlackList,
                forbiddenSlots = forbiddenSlots,
                forbiddenSlotsToFill = forbiddenSlotsToFill,
            )
        }

    @Suppress("unused")
    private val cleanup = inventoryPlan(inventoryConstraints) {
        val currentInventorySlots = findNonEmptySlotsInInventory()
        val cleanupPlan = CleanupPlanGenerator(cleanupTemplateFromSettings, currentInventorySlots)
            .generatePlan()

        val swaps = when (order) {
            Order.VALUE -> cleanupPlan.swaps.sortedByDescending { it.priority }
            Order.DISTANCE -> InventoryManager.nearestFirst(cleanupPlan.swaps) { it.from }
        }

        var hasSwapped = false
        for (hotbarSwap in swaps) {
            val to = hotbarSwap.to
            require(to is HotbarItemSlot) {
                "Invalid swap target: $to. Only hotbar slots are supported."
            }

            // An earlier swap may have brought it there already
            val from = slotOf(hotbarSwap.from)
            if (from != to) {
                perform(InventoryAction.Click.performSwap(null, from, to))
                hasSwapped = true
            }
        }

        // The plan does not say what becomes of the items its swaps push out of the hotbar, the next one does
        if (hasSwapped) {
            return@inventoryPlan
        }

        val slotsToMerge = cleanupPlan.findSlotsToMerge()
        val slotsToThrow = (currentInventorySlots.filter { it.itemStack.item in itemsBlackList } +
            cleanupPlan.findItemsToThrowOut(currentInventorySlots))
            .distinct()
            .filterNot { InventoryManager.isServerLocked(it.itemStack) }
            .let { slots -> if (order == Order.DISTANCE) InventoryManager.nearestFirst(slots) { it } else slots }

        for (slot in findHotbarArrows()) {
            perform(InventoryAction.Click.performQuickMove(slot = slot))
        }

        for (slot in slotsToMerge) {
            if (!slot.itemStack.isEmpty) {
                // pickup -> pickup all -> pickup to handle remaining items
                perform(InventoryAction.Click.performMergeStack(slot = slot))
            }
        }

        for (slot in slotsToThrow) {
            // Merged into another stack or moved away by now
            if (!slot.itemStack.isEmpty) {
                perform(InventoryAction.Click.performThrow(screen = null, slot), priority = Priority.NOT_IMPORTANT)
            }
        }
    }

    /**
     * Arrows are shot from any slot, so in a hotbar slot that does not ask for them they only take the slot up.
     */
    private fun findHotbarArrows(): List<HotbarItemSlot> {
        val slotTargets = buildSlotTargetMap()
        return Slots.Hotbar.filter { slot ->
            val stack = slot.itemStack
            val target = slotTargets[slot] ?: Slot()
            stack.item is ArrowItem && !target.ignored &&
                Group(ItemGroup.ARROWS) !in target.items && Element(stack.item) !in target.items &&
                !InventoryManager.isServerLocked(stack) &&
                // A shift-click that does not fit leaves the rest behind and would be repeated forever.
                Slots.Inventory.any { it.itemStack.isEmpty || it.itemStack.canMerge(stack) }
        }
    }

}

val GroupOrElement<ItemGroup, Item>.category: ItemCategory
    get() = when (this) {
        is Group -> group.category
        is Element -> when (element) {
            Items.BOW -> ItemType.BOW.defaultCategory
            Items.CROSSBOW -> ItemType.CROSSBOW.defaultCategory
            else -> ItemCategory(ItemType.NONE, ItemSubtype.SpecificItem(element))
        }
    }

private fun toolCategory(mask: Int) = ItemCategory(ItemType.TOOL, ItemSubtype.ToolTypes(mask))
