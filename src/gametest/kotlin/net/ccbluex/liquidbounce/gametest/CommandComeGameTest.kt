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
import net.ccbluex.gametest.harness.TestWorld
import net.ccbluex.gametest.harness.action.setBlock
import net.ccbluex.liquidbounce.features.command.commands.ingame.CommandCome
import net.minecraft.core.BlockPos
import net.minecraft.world.phys.Vec3

/**
 * What `.come` walks to for a FreeCam camera: the top of what it looks down at, water in the way included, and the
 * camera itself where the player flies or there is nothing below to walk onto.
 */
class CommandComeGameTest : SingleplayerGameTest(TestWorld.VOID, {
    run("gamemode survival $playerName")

    val y = origin.y
    // A water pocket and a leaf block beside the stone platform the player starts on
    setBlock(BlockPos(2, y - 2, 0), "minecraft:stone")
    setBlock(BlockPos(2, y - 1, 0), "minecraft:water")
    setBlock(BlockPos(0, y, 1), "minecraft:oak_leaves")
    awaitClient("the water pocket and the leaves") { mc ->
        val level = checkNotNull(mc.level)
        !level.getFluidState(BlockPos(2, y - 1, 0)).isEmpty &&
            !level.getBlockState(BlockPos(0, y, 1)).isAir
    }

    checkTarget("in the air above the platform", Vec3(0.5, y + 10.0, 0.5), Vec3(0.5, y.toDouble(), 0.5))
    checkTarget("standing on the platform", Vec3(0.5, y.toDouble(), 0.5), Vec3(0.5, y.toDouble(), 0.5))
    checkTarget("above the water", Vec3(2.5, y + 10.0, 0.5), Vec3(2.5, y - 1.0, 0.5))
    checkTarget("above the leaves", Vec3(0.5, y + 10.0, 1.5), Vec3(0.5, y + 1.0, 1.5))
    checkTarget("above the void", Vec3(20.5, y + 10.0, 20.5), Vec3(20.5, y + 10.0, 20.5))

    // Flying there is no walk at all
    val flying = client { mc ->
        val player = checkNotNull(mc.player)
        player.abilities.flying = true
        try {
            CommandCome.resolveTarget(Vec3(0.5, y + 10.0, 0.5))
        } finally {
            player.abilities.flying = false
        }
    }
    check(flying == Vec3(0.5, y + 10.0, 0.5)) { "flying: came to $flying instead of the camera" }
})

private fun GameTestScope.checkTarget(what: String, cameraPos: Vec3, expected: Vec3) {
    val target = client { CommandCome.resolveTarget(cameraPos) }
    check(target == expected) { "$what: came to $target instead of $expected" }
}
