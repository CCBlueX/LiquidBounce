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

import net.ccbluex.gametest.harness.SingleplayerGameTest
import net.ccbluex.liquidbounce.features.module.modules.player.autobuff.ModuleAutoBuff
import net.ccbluex.liquidbounce.gametest.harness.configure
import net.ccbluex.liquidbounce.gametest.harness.enable
import net.ccbluex.liquidbounce.utils.client.player
import net.minecraft.world.item.Items

private const val THROW_TICKS = 60

class AutoBuffPotGameTest : SingleplayerGameTest({
    run("difficulty easy")
    run("gamerule minecraft:natural_health_regeneration false")
    run("gamemode survival $playerName")
    run("clear $playerName")
    run("item replace entity $playerName hotbar.1 with splash_potion[potion_contents={potion:\"strong_healing\"}]")
    run("tp $playerName 0.5 ${origin.y} 0.5 0 0")

    fun potions() = player.inventory.countItem(Items.SPLASH_POTION)
    awaitClient("the potion") { potions() == 1 }

    context.restoring(ModuleAutoBuff) {
        configure(ModuleAutoBuff.Rotations, "AngleSmooth" to "Human")
        enable(ModuleAutoBuff)
        run("damage $playerName 14 minecraft:generic")
        awaitClient("the potion to be thrown", THROW_TICKS) { potions() == 0 }
    }
})
