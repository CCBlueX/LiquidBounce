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

import net.ccbluex.liquidbounce.gametest.carried
import net.ccbluex.gametest.harness.SingleplayerGameTest
import net.ccbluex.gametest.harness.TestWorld
import net.ccbluex.liquidbounce.features.module.modules.combat.automace.ModuleAutoMace
import net.ccbluex.liquidbounce.gametest.harness.configure
import net.ccbluex.liquidbounce.gametest.harness.enable
import net.ccbluex.liquidbounce.gametest.restoring
import net.minecraft.world.item.Items

class AutoMaceEdgeClutchGameTest : SingleplayerGameTest(TestWorld.VOID, {
    context.restoring(ModuleAutoMace) {
        run("gamemode survival $playerName")
        run("item replace entity $playerName hotbar.1 with minecraft:wind_charge")
        awaitClient("a wind charge in the hotbar") { mc ->
            checkNotNull(mc.player).inventory.getItem(1).item == Items.WIND_CHARGE
        }
        configure(ModuleAutoMace, "WindChargeClutch" to true)
        enable(ModuleAutoMace)
        run("tp $playerName 5.125 76 0.5 0 0")
        awaitClient("the player starting to fall beyond the platform edge") { mc ->
            val player = checkNotNull(mc.player)
            player.x > 5 && player.y > 70 && player.deltaMovement.y < 0
        }
        client {
            ModuleAutoMace.peakY = 76.0
            ModuleAutoMace.enter(ModuleAutoMace.Phase.RECOVER)
        }
        awaitClient("the wind charge to be thrown over the edge", timeout = 60) { mc ->
            checkNotNull(mc.player).inventory.getItem(1).isEmpty
        }
        ticks(5)
        check(carried("minecraft:wind_charge") == 0)
    }
})
