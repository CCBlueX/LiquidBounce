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
import net.ccbluex.liquidbounce.features.module.modules.player.ModuleSmartEat
import net.ccbluex.liquidbounce.gametest.harness.enable
import net.minecraft.world.item.Items

class SmartEatGameTest : SingleplayerGameTest({
    context.restoring(ModuleSmartEat) {
        run("gamemode survival $playerName")
        run("difficulty easy")
        stock(Items.SNOWBALL, 16)
        input.pressKey { it.keyHotbarSlots[0] }
        run("item replace entity $playerName weapon.offhand with minecraft:cooked_beef 8")
        run("effect give $playerName hunger 6 255")
        awaitClient("hunger") { checkNotNull(it.player).foodData.foodLevel < 15 }
        run("effect clear $playerName")

        enable(ModuleSmartEat)
        awaitClient("SmartEat to eat the steak") { checkNotNull(it.player).foodData.foodLevel > 15 }
        check(carried("minecraft:snowball") == 16) {
            "eating used ${16 - carried("minecraft:snowball")} snowballs"
        }
    }
})
