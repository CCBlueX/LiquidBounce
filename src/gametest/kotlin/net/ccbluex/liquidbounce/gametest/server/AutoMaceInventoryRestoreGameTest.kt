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

import net.ccbluex.gametest.harness.SingleplayerGameTest
import net.ccbluex.gametest.harness.action.awaitServer
import net.ccbluex.liquidbounce.features.module.modules.combat.automace.AutoMaceInventoryRestore
import net.ccbluex.liquidbounce.features.module.modules.combat.automace.queueSwapRestore
import net.minecraft.network.protocol.game.ClientboundSetPlayerInventoryPacket
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.item.Items

class AutoMaceInventoryRestoreGameTest : SingleplayerGameTest({
    val hotbar = 2
    val source = Inventory.SELECTION_SIZE
    run("gamemode survival $playerName")
    run("item replace entity $playerName inventory.0 with minecraft:iron_sword")
    run("item replace entity $playerName hotbar.$hotbar with minecraft:mace[minecraft:damage=1]")
    awaitClient("the borrowed mace and the displaced sword") { mc ->
        val inventory = checkNotNull(mc.player).inventory
        inventory.getItem(hotbar).damageValue == 1 && inventory.getItem(source).item == Items.IRON_SWORD
    }
    client { mc ->
        val player = checkNotNull(mc.player)
        val damaged = player.inventory.getItem(hotbar).copy()
        player.inventory.setItem(hotbar, Items.MACE.defaultInstance)
        queueSwapRestore(player, source, hotbar)
        check(AutoMaceInventoryRestore.isPending)
        player.connection.handleSetPlayerInventory(ClientboundSetPlayerInventoryPacket(hotbar, damaged))
        check(player.inventory.getItem(hotbar).damageValue == 1)
    }
    awaitServer("items entity $playerName hotbar.$hotbar minecraft:iron_sword")
    awaitServer("items entity $playerName inventory.0 minecraft:mace[minecraft:damage=1]")
})
