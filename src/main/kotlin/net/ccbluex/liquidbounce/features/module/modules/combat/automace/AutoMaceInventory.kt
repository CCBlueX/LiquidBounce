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
        if (!hasBorrowedFrom(i) && matches(p.getInventory().getItem(i))) return i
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

internal fun ModuleAutoMace.mace(p: LocalPlayer, fall: Double = 0.0, hotbarOnly: Boolean = false): Int {
    var best: Int = -1
    var score: Int = -1
    val limit = if (inventory && !hotbarOnly) Inventory.INVENTORY_SIZE else Inventory.SELECTION_SIZE
    for (i in 0..<limit) {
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

context(_: InventoryPlan)
internal suspend fun ModuleAutoMace.stageMace(p: LocalPlayer): Boolean {
    if (mace(p, hotbarOnly = true) >= 0) return true
    val mace = mace(p)
    if (mace < 0 || !p.onGround() || maceSource >= 0) return false
    val hotbar = spareHotbar(p) ?: return false
    if (!trySwap(mace, hotbar)) return false
    maceSource = mace
    maceHotbar = hotbar
    return true
}

context(_: InventoryPlan)
internal suspend fun ModuleAutoMace.stageAxe(p: LocalPlayer) {
    if (!shieldSmash || !p.onGround() || axeSource >= 0) return
    val axe = find(p) { it.`is`(ItemTags.AXES) }
    if (axe < Inventory.SELECTION_SIZE) return
    val hotbar = spareHotbar(p) ?: return
    if (!trySwap(axe, hotbar)) return
    axeSource = axe
    axeHotbar = hotbar
}

internal fun axeInHotbar(p: LocalPlayer): Int = (0..<Inventory.SELECTION_SIZE)
    .firstOrNull { p.inventory.getItem(it).`is`(ItemTags.AXES) } ?: -1

internal fun ModuleAutoMace.canRestoreMace(p: LocalPlayer): Boolean =
    maceSource >= 0 && p.inventory.getItem(maceHotbar).let { it.item == Items.MACE || it.isEmpty }
