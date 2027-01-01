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

import net.ccbluex.liquidbounce.utils.inventory.InventoryPlan
import net.ccbluex.liquidbounce.utils.item.getEnchantment
import net.minecraft.client.player.LocalPlayer
import net.minecraft.tags.ItemTags
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.item.enchantment.Enchantments

internal fun ModuleAutoMace.find(p: LocalPlayer, matches: (ItemStack) -> Boolean): Int {
    val selected: Int = p.getInventory().getSelectedSlot()
    if (matches(p.getInventory().getItem(selected))) return selected
    for (i in 0..<(if (inventory) Inventory.INVENTORY_SIZE else Inventory.SELECTION_SIZE)) {
        if (matches(p.getInventory().getItem(i))) return i
    }
    return -1
}

internal fun ModuleAutoMace.charge(p: LocalPlayer, hotbarOnly: Boolean = false): Int {
    if (p.getCooldowns().isOnCooldown(Items.WIND_CHARGE.getDefaultInstance())) return -1
    return if (p.getOffhandItem().`is`(Items.WIND_CHARGE)) {
        Inventory.SLOT_OFFHAND
    } else {
        (0..<(if (hotbarOnly || !inventory) Inventory.SELECTION_SIZE else Inventory.INVENTORY_SIZE))
            .firstOrNull { p.inventory.getItem(it).item == Items.WIND_CHARGE } ?: -1
    }
}

context(_: InventoryPlan)
internal suspend fun ModuleAutoMace.stageWindCharges(p: LocalPlayer) {
    if (!inventory) return
    val ready = (0..<Inventory.SELECTION_SIZE).sumOf { slot ->
        p.inventory.getItem(slot).takeIf { it.item == Items.WIND_CHARGE }?.count ?: 0
    } + (if (p.offhandItem.item == Items.WIND_CHARGE) p.offhandItem.count else 0)
    if (ready >= 2) return
    val source = (Inventory.SELECTION_SIZE..<Inventory.INVENTORY_SIZE)
        .firstOrNull { p.inventory.getItem(it).item == Items.WIND_CHARGE } ?: return
    stageProjectile(p, source)
}

internal fun ModuleAutoMace.mace(p: LocalPlayer): Int {
    return mace(p, 0.0)
}

internal fun ModuleAutoMace.mace(p: LocalPlayer, fall: Double): Int {
    var best: Int = -1
    var score: Int = -1
    for (i in 0..<(if (inventory) Inventory.INVENTORY_SIZE else Inventory.SELECTION_SIZE)) {
        val stack: ItemStack = p.getInventory().getItem(i)
        if (!stack.`is`(Items.MACE)) continue
        var rating: Int =
            stack.getEnchantment(if (fall >= 5) Enchantments.DENSITY else Enchantments.BREACH)
        if (chain) rating += 10 * stack.getEnchantment(Enchantments.WIND_BURST)
        if (rating > score) {
            best = i
            score = rating
        }
    }
    return best
}

context(plan: InventoryPlan)
internal suspend fun ModuleAutoMace.prepareAxe(p: LocalPlayer, mace: Int): Int {
    val axe: Int = find(p, { stack -> stack.`is`(ItemTags.AXES) })
    if (axe < Inventory.SELECTION_SIZE) return axe
    if (axeSource >= 0) return -1
    val fast: Int = fastHotbar(p, true)
    var spare: Int = -1
    for (i in Inventory.SELECTION_SIZE - 1 downTo 0) {
        if (i == heldSlot || i == chargeSlot || i == mace || i == maceHotbar || i == fast || hasStagedProjectile(i)) {
            continue
        }
        spare = i
        if (p.getInventory().getItem(i).isEmpty()) break
    }
    if (spare < 0) return -1
    swap(axe, spare)
    axeSource = axe
    axeHotbar = spare
    return spare
}

context(plan: InventoryPlan)
internal suspend fun ModuleAutoMace.prepareMace(p: LocalPlayer, fall: Double): Int {
    val slot: Int = mace(p, fall)
    if (slot < Inventory.SELECTION_SIZE) return slot
    if (maceSource >= 0) restoreMace(p)
    var spare: Int = -1
    for (i in 0..<Inventory.SELECTION_SIZE) {
        val item: ItemStack = p.getInventory().getItem(i)
        if (
            i == heldSlot ||
                i == chargeSlot ||
                i == axeHotbar ||
                hasStagedProjectile(i) ||
                item.`is`(Items.MACE) ||
                item.`is`(Items.WIND_CHARGE)
        ) {
            continue
        }
        spare = i
        if (item.isEmpty()) break
    }
    if (spare < 0) return slot
    swap(slot, spare)
    maceSource = slot
    maceHotbar = spare
    return spare
}

context(plan: InventoryPlan)
internal suspend fun ModuleAutoMace.restoreMace(p: LocalPlayer) {
    if (canRestoreMace(p)) {
        swap(maceSource, maceHotbar)
    }
    maceHotbar = -1
    maceSource = maceHotbar
}

internal fun ModuleAutoMace.canRestoreMace(p: LocalPlayer): Boolean =
    maceSource >= 0 && p.inventory.getItem(maceHotbar).let { it.item == Items.MACE || it.isEmpty }
