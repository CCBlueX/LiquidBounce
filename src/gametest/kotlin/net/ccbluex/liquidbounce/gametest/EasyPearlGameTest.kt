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
import net.ccbluex.liquidbounce.features.module.modules.misc.ModuleEasyPearl
import net.ccbluex.liquidbounce.gametest.harness.enable
import net.ccbluex.liquidbounce.utils.aiming.RotationManager
import net.ccbluex.liquidbounce.utils.client.player
import net.minecraft.world.item.Items
import net.minecraft.world.phys.Vec3

private const val SETTLE_TICKS = 10
private const val FLIGHT_TICKS = 100

class EasyPearlGameTest : SingleplayerGameTest({
    run("gamemode survival $playerName")
    run("gamerule spawn_mobs false")

    context.restoring(ModuleEasyPearl) {
        enable(ModuleEasyPearl)

        val spot = lookAtFloor(pitch = 6f)
        usePearl()
        awaitClient("the pearl to land where the player looked", FLIGHT_TICKS) {
            player.position().closerThan(spot, 2.0)
        }

        val y = origin.y
        run("fill -2 ${y + 2} -2 2 ${y + 2} 20 stone")
        lookAtFloor(pitch = 2.4f)
        usePearl()
        val isStuck = client {
            ModuleEasyPearl.currentTargetRotation != null || RotationManager.currentRotation != null
        }
        check(!isStuck) { "the view is held for a throw that cannot get there" }
        check(client { player.inventory.countItem(Items.ENDER_PEARL) } == 1) { "a pearl hit the ceiling" }
    }
})

private fun GameTestScope.lookAtFloor(pitch: Float): Vec3 {
    run("tp $playerName 0.5 ${origin.y} 0.5 0 $pitch")
    stock(Items.ENDER_PEARL, 1)
    ticks(SETTLE_TICKS)
    return client { player.pick(1000.0, 0f, false).location }
}

private fun GameTestScope.usePearl() {
    input.holdKey { it.keyUse }
    ticks(1)
    input.releaseKey { it.keyUse }
    ticks(SETTLE_TICKS)
}
