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

package net.ccbluex.liquidbounce.utils.inventory

import net.ccbluex.liquidbounce.utils.client.SilentHotbar
import net.ccbluex.liquidbounce.utils.client.interaction
import net.ccbluex.liquidbounce.utils.client.mc
import net.ccbluex.liquidbounce.utils.client.player
import net.ccbluex.liquidbounce.utils.entity.useItem
import net.ccbluex.liquidbounce.utils.kotlin.Priority
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.inventory.ContainerInput
import net.minecraft.world.item.ItemStack

sealed interface InventoryAction {

    fun canPerformAction(inventoryConstraints: InventoryConstraints): Boolean

    fun performAction(): Boolean

    fun requiresPlayerInventoryOpen(): Boolean

    @JvmRecord
    data class Click(
        val screen: AbstractContainerScreen<*>? = null,
        val slot: ItemSlot,
        val button: Int,
        val actionType: ContainerInput,
    ) : InventoryAction {

        companion {

            fun performThrow(
                screen: AbstractContainerScreen<*>? = null,
                slot: ItemSlot
            ) = Click(
                screen,
                slot = slot,
                button = 1,
                actionType = ContainerInput.THROW
            )

            fun performQuickMove(
                screen: AbstractContainerScreen<*>? = null,
                slot: ItemSlot
            ) = Click(
                screen,
                slot = slot,
                button = 0,
                actionType = ContainerInput.QUICK_MOVE
            )

            fun performSwap(
                screen: AbstractContainerScreen<*>? = null,
                from: ItemSlot,
                to: HotbarItemSlot
            ) = Click(
                screen,
                slot = from,
                button = to.inventorySlot,
                actionType = ContainerInput.SWAP
            )

            fun performPickupAll(
                screen: AbstractContainerScreen<*>? = null,
                slot: ItemSlot
            ) = Click(
                screen,
                slot = slot,
                button = 0,
                actionType = ContainerInput.PICKUP_ALL
            )

            fun performPickup(
                screen: AbstractContainerScreen<*>? = null,
                slot: ItemSlot
            ) = Click(
                screen,
                slot = slot,
                button = 0,
                actionType = ContainerInput.PICKUP
            )

            /**
             * pickup -> pickup all -> pickup to handle remaining items
             */
            fun performMergeStack(
                screen: AbstractContainerScreen<*>? = null,
                slot: ItemSlot,
            ) = listOf(
                performPickup(screen, slot = slot),
                performPickupAll(screen, slot = slot),
                performPickup(screen, slot = slot),
            )

        }

        override fun canPerformAction(inventoryConstraints: InventoryConstraints): Boolean {
            // Check constrains
            if (!inventoryConstraints.passesRequirements(this)) {
                return false
            }

            val requiresEmptyCursor = actionType != ContainerInput.PICKUP && actionType != ContainerInput.PICKUP_ALL
            if (requiresEmptyCursor && !player.containerMenu.carried.isEmpty) {
                return false
            }

            if (actionType == ContainerInput.SWAP &&
                button == Inventory.SLOT_OFFHAND &&
                !HotbarItemSlot.OFFHAND.canBeSwapTarget
            ) {
                return false
            }

            // Screen is null, which means we are targeting the player inventory. Falling through would let an open
            // InventoryScreen (also container 0) skip the checks of canClickPlayerInventory.
            if (requiresPlayerInventoryOpen()) {
                return InventoryManager.canClickPlayerInventory
            }

            // Check if current screen is the same as the screen we want to interact with
            val screen = mc.gui.screen() as? AbstractContainerScreen<*> ?: return false
            return screen.syncId == this.screen.syncId
        }

        override fun performAction(): Boolean {
            val slotId = slot.getIdForServer(screen) ?: return false
            interaction.handleContainerInput(screen?.syncId ?: 0, slotId, button, actionType, player)
            InventoryManager.lastClickedSlot = slotId

            return true
        }

        fun performMissClick(): Boolean {
            if (slot !is ContainerItemSlot || screen == null) {
                return false
            }

            val itemsInContainer = screen.getSlotsInContainer()
            // Find the closest item to the slot which is empty
            val closestEmptySlot = itemsInContainer
                .filter { it.itemStack.isEmpty }
                .minByOrNull { slot.distance(it) } ?: return false

            val slotId = closestEmptySlot.getIdForServer(screen)
            interaction.handleContainerInput(screen.syncId, slotId, 0, ContainerInput.PICKUP, player)
            InventoryManager.lastClickedSlot = slotId
            return true
        }

        override fun requiresPlayerInventoryOpen() = screen == null

    }

    @JvmRecord
    data class UseItem @JvmOverloads constructor(
        val hotbarItemSlot: HotbarItemSlot,
        val requester: Any? = null,
    ) : InventoryAction {

        override fun canPerformAction(inventoryConstraints: InventoryConstraints) =
            !InventoryManager.isInventoryOpen && !isInContainerScreen && !isInInventoryScreen

        override fun performAction(): Boolean {
            SilentHotbar.selectSlotSilently(requester, hotbarItemSlot, 1)
            useItem(hotbarItemSlot.useHand)
            return true
        }

        override fun requiresPlayerInventoryOpen() = false

    }

    @JvmRecord
    data class CloseScreen(
        val screen: AbstractContainerScreen<*>,
    ) : InventoryAction {

        // Check if current handler is the same as the screen we want to close
        override fun canPerformAction(inventoryConstraints: InventoryConstraints) =
            player.containerMenu.containerId == screen.syncId

        override fun performAction(): Boolean {
            player.closeContainer()
            return true
        }

        override fun requiresPlayerInventoryOpen() = false

    }

    @JvmRecord
    data class Creative(
        val itemStack: ItemStack,
        val slot: ItemSlot? = null,
    ) : InventoryAction {

        companion {
            fun performThrow(itemStack: ItemStack) = Creative(itemStack)

            fun performFillSlot(itemStack: ItemStack, slot: ItemSlot) = Creative(itemStack, slot)
        }

        override fun canPerformAction(inventoryConstraints: InventoryConstraints): Boolean {
            // Check constrains
            if (!inventoryConstraints.passesRequirements(this)) {
                return false
            }

            // Screen is null, which means we are targeting the player inventory
            if (requiresPlayerInventoryOpen() && player.containerMenu.isPlayerInventory &&
                !interaction.isServerControlledInventory &&
                !InventoryManager.isContainerOpenPending &&
                !InventoryManager.isUseItemPending
            ) {
                return true
            }

            return player.isCreative
        }

        override fun performAction(): Boolean {
            val slot = slot

            if (slot != null) {
                val slotId = slot.getIdForServer(null) ?: return false
                interaction.handleCreativeModeItemAdd(itemStack, slotId)
                InventoryManager.lastClickedSlot = slotId
            } else {
                interaction.handleCreativeModeItemDrop(itemStack)
            }
            return true
        }

        override fun requiresPlayerInventoryOpen() = false

    }

    /**
     * A chained inventory action is a list of inventory actions that have to be executed in order
     * and CANNOT be stopped in between
     */
    @JvmRecord
    data class Chain(
        val inventoryConstraints: InventoryConstraints,
        val actions: List<InventoryAction>,
        val priority: Priority,
    ) {

        fun canPerformAction(): Boolean {
            return actions.all { action -> action.canPerformAction(inventoryConstraints) }
        }

        fun requiresInventoryOpen() = actions.any { it is Click && it.screen == null }

        fun canContinue() = actions.all {
            if (it is Click) {
                it.screen.syncId == player.containerMenu.containerId
            } else {
                it.canPerformAction(inventoryConstraints)
            }
        }

    }

}
