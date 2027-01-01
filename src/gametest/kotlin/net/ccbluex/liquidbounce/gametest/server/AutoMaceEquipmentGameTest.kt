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
package net.ccbluex.liquidbounce.gametest.server

import java.util.EnumSet
import java.util.concurrent.atomic.AtomicBoolean
import net.ccbluex.gametest.harness.GameTestScope
import net.ccbluex.gametest.harness.SingleplayerGameTest
import net.ccbluex.gametest.harness.action.awaitServer
import net.ccbluex.liquidbounce.event.EventListener
import net.ccbluex.liquidbounce.event.events.PacketEvent
import net.ccbluex.liquidbounce.event.events.TransferOrigin
import net.ccbluex.liquidbounce.features.module.modules.combat.automace.ModuleAutoMace
import net.ccbluex.liquidbounce.gametest.harness.configure
import net.ccbluex.liquidbounce.gametest.harness.disable
import net.ccbluex.liquidbounce.gametest.harness.enable
import net.ccbluex.liquidbounce.gametest.restoring
import net.ccbluex.liquidbounce.utils.inventory.InventoryManager
import net.ccbluex.liquidbounce.utils.inventory.InventoryRequirements
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket
import net.minecraft.network.protocol.game.ServerboundUseItemPacket
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.monster.zombie.Husk
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.item.Items

class AutoMaceWindStorageGameTest : SingleplayerGameTest({
    context.restoring(ModuleAutoMace) {
        testStoredEquipment()
    }
})

private fun GameTestScope.testStoredEquipment() {
    val y = origin.y
    val source = Inventory.SELECTION_SIZE + 4
    val maceSource = Inventory.SELECTION_SIZE + 5
    run("gamemode survival $playerName")
    run("difficulty easy")
    run("fill -4 ${y - 1} -4 4 ${y - 1} 6 minecraft:stone")
    run("tp $playerName 0.5 $y 0.5 0 0")
    run("item replace entity $playerName hotbar.0 with minecraft:iron_sword")
    run("item replace entity $playerName inventory.5 with minecraft:mace")
    run("item replace entity $playerName inventory.4 with minecraft:wind_charge 2")
    run("summon minecraft:husk 0.5 $y 2.8 {NoAI:1b,Silent:1b,PersistenceRequired:1b}")
    awaitClient("the wind charges and mace to arrive") { mc ->
        val player = checkNotNull(mc.player)
        player.onGround() && player.inventory.getItem(source).item == Items.WIND_CHARGE &&
            player.inventory.getItem(maceSource).item == Items.MACE &&
            checkNotNull(mc.level).entitiesForRendering().any { it is Husk && it.isAlive }
    }
    configure(ModuleAutoMace, "Inventory" to true)
    configure(ModuleAutoMace.inventoryConstraints, "Requires" to EnumSet.of(InventoryRequirements.NO_MOVEMENT))
    val swapped = AtomicBoolean()
    val usedAfterClose = AtomicBoolean()
    val listener = object : EventListener {}
    listener.on(PacketEvent::class.java) { event ->
        if (event.origin == TransferOrigin.OUTGOING && !event.isCancelled) {
            when (event.packet) {
                is ServerboundContainerClickPacket -> swapped.set(true)
                is ServerboundUseItemPacket -> {
                    usedAfterClose.set(swapped.get() && !InventoryManager.isInventoryOpen)
                }
            }
        }
    }.use {
        enable(ModuleAutoMace)
        awaitClient("a staged wind charge to launch after the inventory closes") { usedAfterClose.get() }
        awaitClient("the launch with the mace in the hotbar") { mc ->
            val player = checkNotNull(mc.player)
            player.deltaMovement.y > 0.4 && (0..<Inventory.SELECTION_SIZE).any {
                player.inventory.getItem(it).item == Items.MACE
            }
        }
        disable(ModuleAutoMace)
    }
    awaitServer("items entity $playerName inventory.4 minecraft:wind_charge")
    awaitServer("items entity $playerName inventory.5 minecraft:mace")
}

class AutoMaceChestRestoreGameTest : SingleplayerGameTest({
    val source = Inventory.SELECTION_SIZE + 3
    run("gamemode survival $playerName")
    run("item replace entity $playerName armor.chest with minecraft:diamond_chestplate[minecraft:damage=1]")
    run("item replace entity $playerName inventory.3 with minecraft:elytra")
    awaitClient("the damaged chestplate and the stowed elytra") { mc ->
        val player = checkNotNull(mc.player)
        player.getItemBySlot(EquipmentSlot.CHEST).damageValue == 1 &&
            player.inventory.getItem(source).item == Items.ELYTRA
    }
    client { mc ->
        val player = checkNotNull(mc.player)
        ModuleAutoMace.chestSource = source
        ModuleAutoMace.startedWithElytra = true
        ModuleAutoMace.stowedElytra = player.inventory.getItem(source).copy()
        ModuleAutoMace.savedChest = Items.DIAMOND_CHESTPLATE.defaultInstance
        ModuleAutoMace.reset(player)
    }
    awaitServer("items entity $playerName armor.chest minecraft:elytra")
    awaitServer("items entity $playerName inventory.3 minecraft:diamond_chestplate[minecraft:damage=1]")
})
