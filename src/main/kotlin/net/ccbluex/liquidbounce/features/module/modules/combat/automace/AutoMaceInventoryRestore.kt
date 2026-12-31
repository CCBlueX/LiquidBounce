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

import net.ccbluex.liquidbounce.event.EventListener
import net.ccbluex.liquidbounce.event.events.WorldChangeEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.event.requires
import net.ccbluex.liquidbounce.utils.client.mc
import net.ccbluex.liquidbounce.utils.inventory.InventoryAction
import net.ccbluex.liquidbounce.utils.inventory.ItemSlot
import net.ccbluex.liquidbounce.utils.inventory.inventoryPlan
import net.minecraft.client.player.LocalPlayer
import net.minecraft.world.item.ItemStack

internal object AutoMaceInventoryRestore : EventListener {
    private class Restoration(
        val player: LocalPlayer,
        val clicks: List<InventoryAction.Click>,
        val stacks: Map<ItemSlot, ItemStack>,
    ) {
        fun isCurrent() =
            mc.player === player &&
                stacks.all { (slot, stack) ->
                    val current = slot.itemStack
                    if (stack.isDamageableItem) ItemStack.isSameItem(current, stack)
                    else ItemStack.matches(current, stack)
                }
    }

    private val pending = ArrayDeque<Restoration>()
    val isPending
        get() = pending.isNotEmpty()

    @Suppress("unused")
    private val worldHandler = handler<WorldChangeEvent> { pending.clear() }

    @Suppress("unused")
    private val restoreHandler =
        inventoryPlan(ModuleAutoMace.inventoryConstraints) {
            val request = pending.firstOrNull() ?: return@inventoryPlan
            if (!request.isCurrent()) {
                pending.removeFirst()
                return@inventoryPlan
            }
            val player = request.player
            if (
                player.containerMenu !== player.inventoryMenu ||
                    !player.inventoryMenu.carried.isEmpty
            ) {
                return@inventoryPlan
            }
            requires { mc.player === player && pending.firstOrNull() === request }
            perform(request.clicks)
            if (pending.firstOrNull() === request) pending.removeFirst()
        }

    fun enqueue(player: LocalPlayer, clicks: List<InventoryAction.Click>, vararg slots: ItemSlot) {
        pending.addLast(Restoration(player, clicks, slots.associateWith { it.itemStack.copy() }))
    }
}
