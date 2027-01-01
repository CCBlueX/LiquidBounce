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

import net.ccbluex.liquidbounce.event.tickUntil
import net.ccbluex.liquidbounce.event.requires
import net.minecraft.tags.ItemTags
import net.minecraft.core.component.DataComponents
import net.minecraft.world.item.Items
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Item
import net.ccbluex.liquidbounce.utils.inventory.InventoryManager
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
    if (InventoryManager.isInventoryOpen) return false
    val previous = p.inventory.selectedSlot
    val fromInventory = slot >= Inventory.SELECTION_SIZE
    val reserved = setOf(previous, heldSlot, maceHotbar, axeHotbar, chestSource)
    val equippedSlot =
        if (fromInventory) {
            val candidates = (0..<Inventory.SELECTION_SIZE).filterNot {
                it in reserved || hasStagedProjectile(it) || it == wingsHotbar
            }
            candidates.firstOrNull { p.inventory.getItem(it).isEmpty } ?: candidates.firstOrNull() ?: return false
        } else {
            slot
        }
    if (fromInventory) swap(slot, equippedSlot)
    try {
        if (fromInventory && InventoryManager.isInventoryOpen) {
            requires { mc.player === p && mc.gui.screen() == null }
            tickUntil { !InventoryManager.isInventoryOpen }
        }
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

internal class AutoMaceStagedProjectile(
    val source: Int,
    val hotbar: Int,
    val item: Item,
    val previous: ItemStack,
) {
    fun canRestore(p: LocalPlayer): Boolean {
        val current = p.inventory.getItem(hotbar)
        return (current.isEmpty || current.item == item) && ItemStack.matches(previous, p.inventory.getItem(source))
    }
}

context(_: InventoryPlan)
internal suspend fun ModuleAutoMace.stageProjectile(p: LocalPlayer, source: Int): Boolean {
    if (!inventory || source !in Inventory.SELECTION_SIZE..<Inventory.INVENTORY_SIZE) return false
    val item = p.inventory.getItem(source)
    if (item.isEmpty || stagedProjectiles.any { it.item == item.item }) return false
    val hotbar = projectileHotbar(p) ?: return false
    val staged = AutoMaceStagedProjectile(source, hotbar, item.item, p.inventory.getItem(hotbar).copy())
    swap(source, hotbar)
    stagedProjectiles.add(staged)
    return true
}

private fun ModuleAutoMace.projectileHotbar(p: LocalPlayer): Int? {
    val candidates = (0..<Inventory.SELECTION_SIZE).filter { slot ->
        slot != p.inventory.selectedSlot && slot != heldSlot && slot != chargeSlot &&
            slot != maceHotbar && slot != axeHotbar && slot != chestSource && !hasStagedProjectile(slot) &&
            slot != wingsHotbar
    }
    return candidates.firstOrNull { p.inventory.getItem(it).isEmpty }
        ?: candidates.firstOrNull { slot ->
            val item = p.inventory.getItem(slot)
            val essential = item.item == Items.WIND_CHARGE || item.item == Items.ENDER_PEARL ||
                item.item == Items.MACE || item.item == Items.ELYTRA
            !essential && !item.has(DataComponents.PIERCING_WEAPON) && !item.`is`(ItemTags.AXES)
        }
}

internal fun ModuleAutoMace.hasStagedProjectile(slot: Int): Boolean = stagedProjectiles.any { it.hotbar == slot }
