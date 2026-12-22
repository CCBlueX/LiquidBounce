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
import net.ccbluex.gametest.harness.action.awaitAnswer
import net.ccbluex.gametest.harness.action.fill
import net.ccbluex.liquidbounce.features.module.modules.misc.ModuleAutoPearl
import net.ccbluex.liquidbounce.gametest.harness.enable
import net.ccbluex.liquidbounce.utils.math.bottomCenter
import net.minecraft.client.KeyMapping
import net.minecraft.client.Options
import net.minecraft.core.BlockPos
import net.minecraft.world.item.Items

private const val PEARLS = 16
private const val SETTLE_TICKS = 20

class AutoPearlGameTest : SingleplayerGameTest({
    context.restoring(ModuleAutoPearl) {
        run("effect give $playerName resistance infinite 4")
        enable(ModuleAutoPearl)

        val platform = origin.offset(0, 5, 34)
        fill(platform.offset(-4, -1, -4), platform.offset(4, -1, 4), "stone")
        follows(platform)

        follows(origin.south(35), Options::keyUp, Options::keySprint, Options::keyJump)
        follows(origin.offset(20, 0, 20), Options::keyUp, Options::keySprint)

        fill(origin.offset(-10, 0, 4), origin.offset(10, 8, 4), "stone")
        val behindWall = origin.south(16)
        check(!throwsAfter(behindWall)) { "threw a pearl at $behindWall over the wall" }
    }
})

private fun GameTestScope.follows(landing: BlockPos, vararg keys: (Options) -> KeyMapping) {
    check(throwsAfter(landing, *keys)) { "threw no pearl at $landing" }
    awaitAnswer("execute unless entity @e[type=ender_pearl]", "Test passed")
    ticks(SETTLE_TICKS)

    val end = context.playerPosition()
    check(end.closerThan(landing.bottomCenter, 3.0)) { "the pearl for $landing took the player to $end" }
}

private fun GameTestScope.throwsAfter(landing: BlockPos, vararg keys: (Options) -> KeyMapping): Boolean {
    run("tp $playerName 0.5 ${origin.y} 0.5 0 0")
    stock(Items.ENDER_PEARL, PEARLS)
    keys.forEach { input.holdKey(it) }
    try {
        ticks(SETTLE_TICKS)
        run("summon ender_pearl ${landing.x + 0.5} ${landing.y + 2} ${landing.z + 0.5}")
        repeat(SETTLE_TICKS) {
            ticks(1)
            if (client { checkNotNull(it.player).inventory.countItem(Items.ENDER_PEARL) } < PEARLS) {
                return true
            }
        }
        return false
    } finally {
        keys.forEach { input.releaseKey(it) }
    }
}
