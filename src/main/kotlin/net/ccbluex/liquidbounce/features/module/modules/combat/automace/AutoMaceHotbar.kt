/*
 * This file is part of LiquidBounce (https://github.com/CCBlueX/LiquidBounce)
 *
 * Copyright (c) 2015 - 2026 CCBlueX
 *
 * LiquidBounce is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package net.ccbluex.liquidbounce.features.module.modules.combat.automace

import net.ccbluex.liquidbounce.utils.inventory.ArmorItemSlot
import net.ccbluex.liquidbounce.utils.inventory.HotbarItemSlot
import net.ccbluex.liquidbounce.utils.inventory.InventoryAction
import net.ccbluex.liquidbounce.utils.inventory.InventoryItemSlot
import net.ccbluex.liquidbounce.utils.inventory.InventoryPlan
import net.ccbluex.liquidbounce.utils.inventory.ItemSlot
import net.minecraft.client.player.LocalPlayer
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items

internal fun ModuleAutoMace.usableWings(stack: ItemStack): Boolean =
    stack.item == Items.ELYTRA && LivingEntity.canGlideUsing(stack, EquipmentSlot.CHEST)

private fun chestSwap(source: Int): List<InventoryAction.Click> {
    if (Inventory.isHotbarSlot(source)) {
        return listOf(swapAction(ArmorItemSlot.CHEST, source))
    }
    val storage = storageSlot(source)
    val chest = InventoryAction.Click.performPickup(slot = ArmorItemSlot.CHEST)
    val pickup = InventoryAction.Click.performPickup(slot = storage)
    return when {
        storage.itemStack.isEmpty -> listOf(chest, pickup)
        ArmorItemSlot.CHEST.itemStack.isEmpty -> listOf(pickup, chest)
        else -> listOf(pickup, chest, pickup)
    }
}

context(plan: InventoryPlan)
internal suspend fun swapChest(source: Int) {
    plan.perform(chestSwap(source))
}

context(plan: InventoryPlan)
internal suspend fun ModuleAutoMace.restoreChest(p: LocalPlayer) {
    if (shouldRestoreChest(p)) {
        swapChest(chestSource)
        if (p.getItemBySlot(EquipmentSlot.CHEST).item != Items.ELYTRA && p.isFallFlying) {
            p.stopFallFlying()
        }
    }
    chestSource = -1
    savedChest = ItemStack.EMPTY
}

internal fun ModuleAutoMace.queueChestRestore(p: LocalPlayer?) {
    if (p != null && shouldRestoreChest(p)) {
        val slot =
            if (Inventory.isHotbarSlot(chestSource)) HotbarItemSlot(chestSource)
            else storageSlot(chestSource)
        AutoMaceInventoryRestore.enqueue(p, chestSwap(chestSource), ArmorItemSlot.CHEST, slot)
    }
    chestSource = -1
    savedChest = ItemStack.EMPTY
}

private fun ModuleAutoMace.shouldRestoreChest(p: LocalPlayer): Boolean =
    chestSource >= 0 &&
        p.getItemBySlot(EquipmentSlot.CHEST).item == Items.ELYTRA &&
        ItemStack.isSameItemSameComponents(savedChest, p.inventory.getItem(chestSource))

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
        select(p, equippedSlot)
        return action()
    } finally {
        if (p.inventory.selectedSlot == equippedSlot) select(p, previous)
        if (fromInventory) queueSwapRestore(p, slot, equippedSlot)
    }
}

internal fun ModuleAutoMace.select(p: LocalPlayer, slot: Int) {
    p.inventory.selectedSlot = slot
    checkNotNull(mc.gameMode).ensureHasSentCarriedItem()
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

private fun storageSlot(slot: Int) = InventoryItemSlot(slot - Inventory.SELECTION_SIZE)

private fun swapAction(from: ItemSlot, hotbar: Int) =
    InventoryAction.Click.performSwap(from = from, to = HotbarItemSlot(hotbar))
