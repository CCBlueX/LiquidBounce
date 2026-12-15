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
package net.ccbluex.liquidbounce.features.module.modules.world.scaffold

import net.ccbluex.liquidbounce.config.types.group.ValueGroup
import net.ccbluex.liquidbounce.features.module.modules.player.invcleaner.ModuleInventoryCleaner
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.features.ScaffoldAutoBlockFeature
import net.ccbluex.liquidbounce.utils.client.SilentHotbar
import net.ccbluex.liquidbounce.utils.client.player
import net.ccbluex.liquidbounce.utils.client.world
import net.ccbluex.liquidbounce.utils.collection.blockSortedSetOf
import net.ccbluex.liquidbounce.utils.item.PreferAverageHardBlocks
import net.ccbluex.liquidbounce.utils.item.PreferFavourableBlocks
import net.ccbluex.liquidbounce.utils.item.PreferFullCubeBlocks
import net.ccbluex.liquidbounce.utils.item.PreferSolidBlocks
import net.ccbluex.liquidbounce.utils.item.PreferStackSize
import net.ccbluex.liquidbounce.utils.item.PreferWalkableBlocks
import net.ccbluex.liquidbounce.utils.item.getBlock
import net.ccbluex.liquidbounce.utils.sorting.ComparatorChain
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.InteractionHand
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.level.block.BaseEntityBlock
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.FallingBlock

object ScaffoldBlockItemSelection : ValueGroup("BlockItemSelection") {

    /**
     * A list of blocks which may not be placed (apart from the usual checks), so inv cleaner and scaffold
     * won't count them as blocks
     */
    private val disallowedBlocksToPlace by blocks(
        name = "Disallowed",
        default = blockSortedSetOf(
            Blocks.TNT,
            Blocks.COBWEB,
            Blocks.NETHER_PORTAL,
        )
    )

    /**
     * @see [ScaffoldBlockItemSelection.isBlockUnfavourable]
     */
    private val unfavorableBlocksToPlace by blocks(
        name = "Unfavorable",
        default = blockSortedSetOf(
            Blocks.CRAFTING_TABLE,
            Blocks.JIGSAW,
            Blocks.SMITHING_TABLE,
            Blocks.FLETCHING_TABLE,
            Blocks.ENCHANTING_TABLE,
            Blocks.CAULDRON,
            Blocks.MAGMA_BLOCK,
        )
    )

    fun isValidBlock(stack: ItemStack?): Boolean {
        if (stack == null) {
            return false
        }

        val block = stack.getBlock() ?: return false
        val defaultState = block.defaultBlockState()

        return when {
            !defaultState.entityCanStandOnFace(world, BlockPos.ZERO, player, Direction.UP) -> {
                false
            }
            // We don't want to suicide...
            block is FallingBlock -> false
            else -> !disallowedBlocksToPlace.contains(block)
        }
    }

    /**
     * Special handling for unfavourable blocks (like crafting tables, slabs, etc.):
     * - [ModuleScaffold]: Unfavourable blocks are only used when there is no other option left
     * - [ModuleInventoryCleaner]: Unfavourable blocks are not used as blocks by inv-cleaner.
     */
    fun isBlockUnfavourable(stack: ItemStack): Boolean {
        val block = stack.getBlock() ?: return true
        return when {
            // We dislike slippery blocks...
            block.friction > 0.6F -> true
            // We dislike soul sand and slime...
            block.speedFactor < 1.0F -> true
            // We hate honey...
            block.jumpFactor < 1.0F -> true
            // We don't want to place bee hives, chests, spawners, etc.
            block is BaseEntityBlock -> true
            // We don't like slabs etc.
            !block.defaultBlockState().isCollisionShapeFullBlock(ModuleScaffold.mc.level!!, BlockPos.ZERO) -> true
            // Is there a hard coded answer?
            else -> block in unfavorableBlocksToPlace
        }
    }

    private val BLOCK_COMPARATOR_FOR_HOTBAR =
        ComparatorChain(
            PreferFavourableBlocks,
            PreferSolidBlocks,
            PreferFullCubeBlocks,
            PreferWalkableBlocks,
            PreferAverageHardBlocks(neutralRange = true),
            PreferStackSize.PREFER_MORE,
            PreferAverageHardBlocks(neutralRange = false),
        )

    internal val blockCount: Int
        get() {
            fun ItemStack.validCount() = if (isValidBlock(this)) this.count else 0

            return player.offhandItem.validCount() + if (ScaffoldAutoBlockFeature.enabled) {
                findPlaceableSlots().sumOf { it.value.validCount() }
            } else {
                player.inventory.getItem(player.inventory.selectedSlot).validCount()
            }
        }

    internal fun selectBlockStack(onSelect: (Block?) -> Unit): ItemStack {
        val blockInHotbar = findBestValidHotbarSlotForTarget() ?: run {
            onSelect(null)
            return ItemStack(Items.SANDSTONE, Items.SANDSTONE.defaultMaxStackSize)
        }
        return player.inventory.getItem(blockInHotbar).also { onSelect(it.getBlock()) }
    }

    internal fun handToPlaceWith(): InteractionHand? {
        val hasBlockInOffHand = isValidBlock(player.offhandItem)
        val hasBlockInMainHand = handleSilentBlockSelection(
            isValidBlock(player.inventory.getItem(player.inventory.selectedSlot)),
            hasBlockInOffHand,
        )

        return when {
            hasBlockInMainHand -> InteractionHand.MAIN_HAND
            hasBlockInOffHand -> InteractionHand.OFF_HAND
            else -> null
        }
    }

    internal fun handleSilentBlockSelection(hasBlockInMainHand: Boolean, hasBlockInOffHand: Boolean): Boolean {
        if (ScaffoldAutoBlockFeature.enabled && !hasBlockInMainHand && !hasBlockInOffHand) {
            val bestMainHandSlot = findBestValidHotbarSlotForTarget()

            if (bestMainHandSlot != null) {
                SilentHotbar.selectSlotSilently(
                    ModuleScaffold,
                    bestMainHandSlot,
                    ScaffoldAutoBlockFeature.slotResetDelay,
                )

                return true
            } else {
                SilentHotbar.resetSlot(ModuleScaffold)
            }
        } else {
            SilentHotbar.resetSlot(ModuleScaffold)
        }

        return hasBlockInMainHand
    }

    private fun findPlaceableSlots() = buildList(Inventory.SELECTION_SIZE) {
        for (i in 0 until Inventory.SELECTION_SIZE) {
            val stack = player.inventory.getItem(i)

            if (isValidBlock(stack)) {
                add(IndexedValue(i, stack))
            }
        }
    }

    private fun findBestValidHotbarSlotForTarget(): Int? {
        val placeableSlots = findPlaceableSlots()
        val doNotUseBelowCount = ScaffoldAutoBlockFeature.doNotUseBelowCount

        val (slot, _) = placeableSlots
            .filter { (_, stack) -> stack.count > doNotUseBelowCount }
            .maxWithOrNull { o1, o2 -> BLOCK_COMPARATOR_FOR_HOTBAR.compare(o1.value, o2.value) }
            ?: placeableSlots.maxWithOrNull { o1, o2 -> BLOCK_COMPARATOR_FOR_HOTBAR.compare(o1.value, o2.value) }
            ?: return null

        return slot
    }

}
