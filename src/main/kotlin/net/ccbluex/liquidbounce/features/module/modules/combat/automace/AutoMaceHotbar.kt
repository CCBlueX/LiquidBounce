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
package net.ccbluex.liquidbounce.features.module.modules.combat.automace

import net.ccbluex.liquidbounce.utils.client.SilentHotbar
import net.ccbluex.liquidbounce.utils.inventory.HotbarItemSlot
import net.ccbluex.liquidbounce.utils.inventory.InventoryAction
import net.ccbluex.liquidbounce.utils.inventory.InventoryItemSlot
import net.ccbluex.liquidbounce.utils.inventory.InventoryPlan
import net.ccbluex.liquidbounce.utils.inventory.ItemSlot
import net.minecraft.client.player.LocalPlayer
import net.minecraft.world.entity.player.Inventory

internal fun ModuleAutoMace.releaseHand(p: LocalPlayer) {
    if (chargeSlot >= 0 && p.inventory.selectedSlot == chargeSlot) select(p, heldSlot)
    chargeSlot = -1
}

context(plan: InventoryPlan)
internal suspend fun ModuleAutoMace.withItem(
    p: LocalPlayer,
    slot: Int,
    action: () -> Boolean,
): Boolean {
    val previous = p.inventory.selectedSlot
    val fromInventory = slot >= Inventory.SELECTION_SIZE
    val reserved = setOf(previous, heldSlot, maceHotbar, axeHotbar, chestSource)
    val equippedSlot =
        if (fromInventory) {
            val candidates = (0..<Inventory.SELECTION_SIZE).filterNot(reserved::contains)
            candidates.firstOrNull { p.inventory.getItem(it).isEmpty } ?: candidates.first()
        } else {
            slot
        }
    if (fromInventory) swap(slot, equippedSlot)
    try {
        if (p.inventory.selectedSlot != previous) return false
        if (!select(p, equippedSlot)) return false
        return action()
    } finally {
        if (p.inventory.selectedSlot == equippedSlot) select(p, previous)
        if (fromInventory) queueSwapRestore(p, slot, equippedSlot)
    }
}

internal fun ModuleAutoMace.select(p: LocalPlayer, slot: Int): Boolean {
    if (!Inventory.isHotbarSlot(slot) || !SilentHotbar.selectSlotSilently(this, slot, 2)) return false
    p.inventory.selectedSlot = slot
    checkNotNull(mc.gameMode).ensureHasSentCarriedItem()
    return true
}

context(plan: InventoryPlan)
internal suspend fun swap(slot: Int, hotbar: Int) {
    plan.perform(swapAction(storageSlot(slot), hotbar))
}

internal fun queueSwapRestore(p: LocalPlayer, slot: Int, hotbar: Int) {
    val from = storageSlot(slot)
    AutoMaceInventoryRestore.enqueue(
        p,
        listOf(swapAction(from, hotbar)),
        from,
        HotbarItemSlot(hotbar),
    )
}

internal fun storageSlot(slot: Int) = InventoryItemSlot(slot - Inventory.SELECTION_SIZE)

internal fun swapAction(from: ItemSlot, hotbar: Int) =
    InventoryAction.Click.performSwap(from = from, to = HotbarItemSlot(hotbar))
