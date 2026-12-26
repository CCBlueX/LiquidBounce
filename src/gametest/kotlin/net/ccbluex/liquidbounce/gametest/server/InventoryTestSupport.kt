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

import net.ccbluex.gametest.harness.GameTestScope
import net.ccbluex.liquidbounce.config.types.group.ValueGroup
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.gametest.harness.setting

internal fun constraintsOf(module: ClientModule) = module.setting<Any>("Constraints") as ValueGroup

internal fun GameTestScope.resetInventory() {
    run("clear $playerName")
    run("execute at $playerName run kill @e[type=item,distance=..16]")
    awaitClient("an empty inventory") {
        val player = checkNotNull(it.player)
        player.inventory.isEmpty && player.containerMenu.carried.isEmpty
    }
}

internal fun GameTestScope.setSlot(slot: String, item: String, count: Int = 1) {
    run("item replace entity $playerName $slot with $item $count")
}

internal fun GameTestScope.useFastConstraints(module: ClientModule, clickDelay: Int = 50) =
    useFastConstraints(constraintsOf(module), clickDelay)

internal fun GameTestScope.useFastConstraints(constraints: ValueGroup, clickDelay: Int = 50) {
    client {
        constraints.setting<Any>("StartDelay").setByString("0..0")
        constraints.setting<Any>("ClickDelay").setByString("$clickDelay..$clickDelay")
        constraints.setting<Any>("CloseDelay").setByString("0..0")
    }
}
