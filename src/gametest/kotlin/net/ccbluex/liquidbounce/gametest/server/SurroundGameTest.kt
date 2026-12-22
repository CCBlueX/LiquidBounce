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
import net.ccbluex.gametest.harness.ServerGameTest
import net.ccbluex.gametest.harness.SingleplayerGameTest
import net.ccbluex.gametest.harness.TestWorld
import net.ccbluex.liquidbounce.features.module.modules.world.ModuleSurround
import net.ccbluex.liquidbounce.gametest.awaitBlocks
import net.ccbluex.liquidbounce.gametest.harness.enable
import net.ccbluex.liquidbounce.gametest.restoring
import net.ccbluex.liquidbounce.gametest.stock
import net.minecraft.core.Direction
import net.minecraft.world.item.Items
import net.minecraft.world.level.block.Blocks

private const val SETTLE_TICKS = 10

class SurroundGameTest : SingleplayerGameTest(TestWorld.VOID, surround)

class SurroundServerGameTest : ServerGameTest(TestWorld.VOID, surround)

private val surround: GameTestScope.() -> Unit = {
    run("gamemode survival $playerName")

    context.restoring(ModuleSurround) {
        val feet = client { checkNotNull(it.player).blockPosition() }
        stock(Items.OBSIDIAN)
        enable(ModuleSurround)
        val sides = Direction.Plane.HORIZONTAL.map { feet.relative(it) }
        awaitBlocks("the four blocks around the player", sides, Blocks.OBSIDIAN)
        ticks(SETTLE_TICKS)
        awaitBlocks("the four blocks to stay", sides, Blocks.OBSIDIAN)
    }
}
