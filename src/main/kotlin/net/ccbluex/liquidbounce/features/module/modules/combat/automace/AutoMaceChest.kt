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

import net.ccbluex.liquidbounce.utils.inventory.ArmorItemSlot
import net.ccbluex.liquidbounce.utils.inventory.HotbarItemSlot
import net.ccbluex.liquidbounce.utils.inventory.InventoryAction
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
internal suspend fun trySwapChest(source: Int): Boolean = plan.tryClicks(chestSwap(source))

context(_: InventoryPlan)
internal suspend fun ModuleAutoMace.prepareLaunchWings(p: LocalPlayer, glider: Boolean, gap: Double) {
    if (!glider || boostPending || gap <= 6 || usableWings(p.getItemBySlot(EquipmentSlot.CHEST))) return
    val source = wings(p)
    if (source >= Inventory.SELECTION_SIZE) stageGlideChest(p, source)
}

context(_: InventoryPlan)
private suspend fun ModuleAutoMace.stageGlideChest(p: LocalPlayer, source: Int) {
    if (wingsStorage >= 0 || chestSource >= 0 || !usableWings(p.inventory.getItem(source))) return
    val spare = (0..<Inventory.SELECTION_SIZE).firstOrNull {
        it != p.inventory.selectedSlot && !isReservedHotbar(it) && p.inventory.getItem(it).isEmpty
    }
    if (spare == null) {
        equipGlideChest(p, source)
        return
    }
    if (!trySwap(source, spare)) return
    wingsStorage = source
    wingsHotbar = spare
}

context(_: InventoryPlan)
internal suspend fun ModuleAutoMace.restoreChest(p: LocalPlayer): Boolean {
    if (!stowedElytra.isEmpty) return true
    val unusedWings = startedWithElytra && phase == ModuleAutoMace.Phase.GLIDE_PREPARE
    if (!hasGlideChest(p) || unusedWings) {
        clearChestSwap()
        return true
    }
    val wings = p.getItemBySlot(EquipmentSlot.CHEST).copy()
    if (!trySwapChest(chestSource)) return false
    if (p.isFallFlying) p.stopFallFlying()
    if (startedWithElytra) stowedElytra = wings else clearChestSwap()
    return true
}

internal fun ModuleAutoMace.queueChestRestore(p: LocalPlayer?) {
    if (p != null) queueGlideEquipmentRestore(p)
    clearChestSwap()
    wingsStorage = -1
    wingsHotbar = -1
}

private fun ModuleAutoMace.queueGlideEquipmentRestore(p: LocalPlayer) {
    if (chestSource < 0 && wingsStorage < 0) return
    val clicks = mutableListOf<InventoryAction.Click>()
    val slots = linkedSetOf<ItemSlot>()
    val restoreChest = if (startedWithElytra) hasStowedWings(p) else hasGlideChest(p)
    if (restoreChest) {
        val slot =
            if (Inventory.isHotbarSlot(chestSource)) {
                HotbarItemSlot(chestSource)
            } else {
                storageSlot(chestSource)
            }
        clicks.addAll(chestSwap(chestSource))
        slots.addAll(listOf(ArmorItemSlot.CHEST, slot))
    }
    if (wingsStorage >= 0 && p.inventory.getItem(wingsStorage).isEmpty &&
        (restoreChest && chestSource == wingsHotbar || p.inventory.getItem(wingsHotbar).item == Items.ELYTRA)) {
        val storage = storageSlot(wingsStorage)
        clicks.add(swapAction(storage, wingsHotbar))
        slots.addAll(listOf(storage, HotbarItemSlot(wingsHotbar)))
    }
    if (clicks.isNotEmpty()) AutoMaceInventoryRestore.enqueue(p, clicks, *slots.toTypedArray())
}

private fun ModuleAutoMace.hasGlideChest(p: LocalPlayer): Boolean =
    chestSource >= 0 &&
        p.getItemBySlot(EquipmentSlot.CHEST).item == Items.ELYTRA &&
        ItemStack.isSameItemSameComponents(savedChest, p.inventory.getItem(chestSource))

private fun ModuleAutoMace.hasStowedWings(p: LocalPlayer): Boolean =
    chestSource >= 0 && !stowedElytra.isEmpty &&
        ItemStack.isSameItem(stowedElytra, p.inventory.getItem(chestSource)) &&
        ItemStack.isSameItem(savedChest, p.getItemBySlot(EquipmentSlot.CHEST))

private fun ModuleAutoMace.clearChestSwap() {
    chestSource = -1
    savedChest = ItemStack.EMPTY
    startedWithElytra = false
    stowedElytra = ItemStack.EMPTY
}
