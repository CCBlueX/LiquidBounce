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
package net.ccbluex.liquidbounce.gametest

import net.ccbluex.gametest.harness.GameTestScope
import net.ccbluex.gametest.harness.SingleplayerGameTest
import net.ccbluex.gametest.harness.action.awaitServer
import net.ccbluex.liquidbounce.event.events.TransferOrigin
import net.ccbluex.liquidbounce.features.module.modules.combat.pearlcatch.ModuleAutoPearlCatch
import net.ccbluex.liquidbounce.gametest.harness.configure
import net.ccbluex.liquidbounce.gametest.harness.enable
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket
import net.minecraft.world.entity.Relative
import net.minecraft.world.item.Items

class AutoPearlCatchGameTest : SingleplayerGameTest({
    run("gamemode survival $playerName")
    context.restoring(ModuleAutoPearlCatch) {
        stock(Items.ENDER_PEARL, 2)
        enable(ModuleAutoPearlCatch)
        awaitClient("AutoPearlCatch to stop without a wind charge") { !ModuleAutoPearlCatch.enabled }
        check(carried("minecraft:ender_pearl") == 2) { "A pearl was used without a wind charge" }

        configure(ModuleAutoPearlCatch, "EquipElytra" to true)
        catchesPearl()
    }
})

private fun GameTestScope.catchesPearl() {
    run("item replace entity $playerName armor.chest with minecraft:iron_chestplate")
    run("item replace entity $playerName hotbar.2 with minecraft:elytra")
    run("item replace entity $playerName hotbar.8 with minecraft:wind_charge 2")
    awaitClient("the elytra and wind charges") { minecraft ->
        val inventory = checkNotNull(minecraft.player).inventory
        inventory.countItem(Items.ELYTRA) == 1 && inventory.countItem(Items.WIND_CHARGE) == 2
    }

    val groundY = serverPosition().y
    countingPackets({ packet ->
        packet is ClientboundPlayerPositionPacket && Relative.Y !in packet.relatives &&
            packet.change.position.y > groundY + 4.0
    }, TransferOrigin.INCOMING) { teleports ->
        enable(ModuleAutoPearlCatch)
        awaitClient("an airborne pearl teleport from the server") { teleports.get() > 0 }
    }

    awaitServer("items entity $playerName armor.chest minecraft:elytra")
    awaitClient("AutoPearlCatch to turn itself off") { !ModuleAutoPearlCatch.enabled }
    check(carried("minecraft:ender_pearl") == 1) { "The attempt did not use exactly one pearl" }
    check(carried("minecraft:wind_charge") == 1) { "The attempt did not use exactly one wind charge" }
    check(carried("minecraft:iron_chestplate") == 1) { "The chestplate was not returned to the inventory" }
}
