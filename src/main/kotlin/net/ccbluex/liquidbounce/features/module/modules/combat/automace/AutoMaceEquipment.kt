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
import net.ccbluex.liquidbounce.utils.item.attackSpeed
import net.ccbluex.liquidbounce.utils.item.getEnchantment
import net.minecraft.client.player.LocalPlayer
import net.minecraft.core.component.DataComponents
import net.minecraft.tags.ItemTags
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.item.BlockItem
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.item.enchantment.Enchantments

internal fun ModuleAutoMace.weapon(p: LocalPlayer): Int {
    if (!autoSwap) return mace(p, hotbarOnly = true)
    val sword: Int = find(p, { s -> s.`is`(ItemTags.SWORDS) })
    if (sword >= 0) return sword
    val fast: Int = fastHotbar(p)
    if (fast >= 0) return fast
    val item: Int = find(p, ModuleAutoMace::fastItem)
    if (item >= 0) return item
    val spare: Int = find(p, { it.isEmpty })
    return if (spare >= 0) spare else mace(p, hotbarOnly = true)
}

internal fun ModuleAutoMace.fastItem(item: ItemStack): Boolean {
    return (item.getItem() is BlockItem || item.has(DataComponents.FOOD)) &&
        item.attackSpeed >= ItemStack.EMPTY.attackSpeed
}

internal fun ModuleAutoMace.fastHotbar(p: LocalPlayer): Int {
    return fastHotbar(p, false)
}

internal fun ModuleAutoMace.fastHotbar(p: LocalPlayer, preferFood: Boolean): Int {
    val slots = 0..<Inventory.SELECTION_SIZE
    slots.firstOrNull { p.inventory.getItem(it).isEmpty }?.let { return it }
    var fallback = -1
    for (slot in slots) {
        val stack = p.inventory.getItem(slot)
        if (!fastItem(stack)) continue
        val preferred = if (preferFood) stack.has(DataComponents.FOOD) else stack.item is BlockItem
        if (preferred) return slot
        if (fallback < 0) fallback = slot
    }
    return fallback
}

context(plan: InventoryPlan)
internal suspend fun ModuleAutoMace.equip(p: LocalPlayer, weapon: Int) {
    original = p.inventory.selectedSlot
    heldSlot = if (Inventory.isHotbarSlot(weapon)) weapon else original
    if (weapon >= Inventory.SELECTION_SIZE) {
        val stack = p.inventory.getItem(weapon).copy()
        if (trySwap(weapon, heldSlot)) {
            borrowed = weapon
            borrowedWeapon = stack
        } else {
            heldSlot = fastHotbar(p).takeIf(Inventory::isHotbarSlot) ?: mace(p, hotbarOnly = true)
        }
    }

    if (!p.onGround() && weapon != original && autoSwap) {
        if (p.getInventory().getItem(original).isEmpty() || fastHotbar(p) == original) {
            chargeSlot = original
        }
        prepareSmashHand(p, p.entityInteractionRange(), 0.0f)
    }
    if (chargeSlot < 0) select(p, heldSlot)
}

internal fun ModuleAutoMace.chargeCount(p: LocalPlayer): Int {
    var count: Int =
        if (p.getOffhandItem().`is`(Items.WIND_CHARGE)) p.getOffhandItem().getCount() else 0
    for (i in 0..<(if (inventory) Inventory.INVENTORY_SIZE else Inventory.SELECTION_SIZE)) {
        if (!(count < 2)) break
        val stack: ItemStack = p.getInventory().getItem(i)
        if (stack.`is`(Items.WIND_CHARGE)) count += stack.getCount()
    }
    return count
}

internal fun ModuleAutoMace.availablePearl(p: LocalPlayer): Int {
    if (
        p.getHealth() + p.getAbsorptionAmount() <= 5 ||
            p.getCooldowns().isOnCooldown(Items.ENDER_PEARL.getDefaultInstance())
    ) {
        return -1
    }
    return if (p.getOffhandItem().`is`(Items.ENDER_PEARL)) {
        Inventory.SLOT_OFFHAND
    } else {
        find(p, { s -> s.`is`(Items.ENDER_PEARL) })
    }
}

internal fun ModuleAutoMace.wings(p: LocalPlayer): Int {
    if (
        !elytraChase ||
            !p.inventoryMenu.getCarried().isEmpty() ||
            !p.inventoryMenu.getSlot(CHEST_SLOT).mayPickup(p)
    ) {
        return -1
    }
    if (usableWings(p.getItemBySlot(EquipmentSlot.CHEST))) {

        val armor: Int =
            find(
                p,
                { s ->
                    !s.isEmpty() &&
                        !s.`is`(Items.ELYTRA) &&
                        p.getEquipmentSlotForItem(s) == EquipmentSlot.CHEST
                },
            )
        return if (armor >= 0) armor else find(p, { it.isEmpty })
    }
    return find(p, ModuleAutoMace::usableWings)
}

internal fun ModuleAutoMace.spear(p: LocalPlayer): Int {
    if (!spearChase || p.getFoodData().getFoodLevel() <= 6) return -1
    return find(
        p,
        { s -> s.has(DataComponents.PIERCING_WEAPON) && s.getEnchantment(Enchantments.LUNGE) > 0 },
    )
}
