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

import com.google.gson.JsonArray
import net.ccbluex.gametest.harness.GameTestScope
import net.ccbluex.gametest.harness.SingleplayerGameTest
import net.ccbluex.gametest.harness.action.aim
import net.ccbluex.gametest.harness.action.awaitServer
import net.ccbluex.gametest.harness.action.setBlock
import net.ccbluex.liquidbounce.config.gson.publicGson
import net.ccbluex.liquidbounce.config.gson.util.GSON_DEFAULT
import net.ccbluex.liquidbounce.features.module.modules.world.ModuleBlockIn
import net.ccbluex.liquidbounce.gametest.harness.configure
import net.ccbluex.liquidbounce.gametest.harness.enable
import net.ccbluex.liquidbounce.gametest.harness.setting
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.entity.Pose
import net.minecraft.world.item.Item
import net.minecraft.world.item.Items
import net.minecraft.world.level.block.Blocks

private const val SETTLE_TICKS = 10
private const val SKIP_TICKS = 40

class BlockInGameTest : SingleplayerGameTest({
    run("gamemode survival $playerName")
    context.restoring(ModuleBlockIn) { fillsAroundPlayer(origin) }
    context.restoring(ModuleBlockIn) { crawls(origin.offset(0, 0, 8)) }
    context.restoring(ModuleBlockIn) { fillsUnderCeiling(origin.offset(8, 0, 8)) }
    context.restoring(ModuleBlockIn) { usesWhitelistedBlock(origin.offset(-8, 0, 8)) }
    context.restoring(ModuleBlockIn) { stopsOnMove(origin.offset(8, 0, 0)) }
    context.restoring(ModuleBlockIn) { skipsBrokenBlocks(origin.offset(-8, 0, 0)) }
})

private fun GameTestScope.fillsAroundPlayer(spot: BlockPos) {
    travel(spot)
    stock(Items.STONE)
    val sides = sides(spot).flatMap { listOf(it, it.above()) }
    val ceiling = spot.above(2)
    enable(ModuleBlockIn)
    awaitBlocks("the eight blocks around the player", sides, Blocks.STONE)
    ticks(SETTLE_TICKS)
    checkAir("the ceiling before jumping", listOf(ceiling))
    jumpInPlace(spot)
    awaitClient("BlockIn to finish after jumping", 400) { !ModuleBlockIn.enabled }
    ticks(SETTLE_TICKS)
    awaitBlocks("the ceiling after landing", listOf(ceiling), Blocks.STONE)
    awaitBlocks("the eight blocks around the player", sides, Blocks.STONE)
    checkAir("the player's own block", listOf(spot))
    checkBlock("the block below the player", spot.below(), Blocks.GRASS_BLOCK)
}

private fun GameTestScope.stopsOnMove(spot: BlockPos) {
    prepare(spot, Items.STONE)
    client {
        ModuleBlockIn.setting<Any>("DisableOn")
            .deserializeFrom(GSON_DEFAULT, JsonArray().apply { add("Move") })
    }
    val targets = surroundings(spot)
    enable(ModuleBlockIn)
    awaitBlocks("the blocks around the player", targets, Blocks.STONE)
    ticks(SETTLE_TICKS)
    check(client { ModuleBlockIn.enabled }) { "BlockIn stopped when it finished with only Move enabled" }
    travel(spot.offset(0, 0, 4))
    awaitClient("BlockIn to stop after moving", 100) { !ModuleBlockIn.enabled }
}

private fun GameTestScope.skipsBrokenBlocks(spot: BlockPos) {
    prepare(spot, Items.DIRT)
    configure(ModuleBlockIn, "AvoidBrokenBlocks" to true, "BrokenBlockWindow" to "10000")
    client { ModuleBlockIn.setting<Any>("DisableOn").deserializeFrom(GSON_DEFAULT, JsonArray()) }
    val targets = surroundings(spot)
    enable(ModuleBlockIn)
    awaitBlocks("the blocks around the player", targets, Blocks.DIRT)
    ticks(SETTLE_TICKS)
    val broken = spot.east()
    breakBlock(broken)
    ticks(SKIP_TICKS)
    checkAir("the broken block within the window", listOf(broken))
    configure(ModuleBlockIn, "AvoidBrokenBlocks" to false)
    awaitBlocks("the broken block to be placed again", listOf(broken), Blocks.DIRT)
    ticks(SETTLE_TICKS)
    awaitBlocks("the refilled block", listOf(broken), Blocks.DIRT)
}


private fun GameTestScope.crawls(spot: BlockPos) {
    val roof = spot.above()
    setBlock(roof, "minecraft:stone")
    awaitServer("block ${roof.x} ${roof.y} ${roof.z} minecraft:stone")
    travel(spot)
    stock(Items.STONE)
    awaitClient("the player to crawl") { it.player?.pose == Pose.SWIMMING }
    val targets = sides(spot)
    enable(ModuleBlockIn)
    awaitClient("BlockIn to finish while crawling", 400) { !ModuleBlockIn.enabled }
    ticks(SETTLE_TICKS)
    awaitBlocks("the blocks around the crawling player", targets, Blocks.STONE)
    checkBlock("the roof above the player", roof, Blocks.STONE)
    checkAir("the player's own block", listOf(spot))
}

private fun GameTestScope.fillsUnderCeiling(spot: BlockPos) {
    val roof = spot.above(2)
    setBlock(roof, "minecraft:stone")
    awaitServer("block ${roof.x} ${roof.y} ${roof.z} minecraft:stone")
    travel(spot)
    stock(Items.STONE)
    val targets = surroundings(spot).filter { it != roof }
    enable(ModuleBlockIn)
    awaitClient("BlockIn to finish under a ceiling", 400) { !ModuleBlockIn.enabled }
    ticks(SETTLE_TICKS)
    awaitBlocks("the side blocks under the ceiling", targets, Blocks.STONE)
    checkBlock("the ceiling above the player", roof, Blocks.STONE)
    checkAir("the player's own block", listOf(spot))
}

private fun GameTestScope.usesWhitelistedBlock(spot: BlockPos) {
    travel(spot)
    run("clear $playerName")
    run("give $playerName minecraft:stone 64")
    run("give $playerName minecraft:dirt 64")
    awaitClient("the stone and dirt") { mc ->
        val inventory = checkNotNull(mc.player).inventory
        inventory.countItem(Items.STONE) == 64 && inventory.countItem(Items.DIRT) == 64
    }
    val support = spot.above(2).east()
    setBlock(support, "minecraft:stone")
    awaitServer("block ${support.x} ${support.y} ${support.z} minecraft:stone")
    configure(ModuleBlockIn, "Filter" to "Whitelist")
    client {
        ModuleBlockIn.setting<Any>("Blocks")
            .deserializeFrom(publicGson, JsonArray().apply { add("minecraft:stone") })
    }
    val targets = surroundings(spot)
    enable(ModuleBlockIn)
    awaitClient("BlockIn to finish with a whitelist", 400) { !ModuleBlockIn.enabled }
    ticks(SETTLE_TICKS)
    awaitBlocks("the blocks of the whitelisted type", targets, Blocks.STONE)
    check(client { checkNotNull(it.player).inventory.countItem(Items.DIRT) == 64 }) {
        "BlockIn used dirt despite the whitelist"
    }
}

private fun GameTestScope.prepare(spot: BlockPos, item: Item) {
    travel(spot)
    stock(item)
    val support = spot.above(2).east()
    setBlock(support, "minecraft:stone")
    awaitServer("block ${support.x} ${support.y} ${support.z} minecraft:stone")
}

private fun GameTestScope.jumpInPlace(spot: BlockPos) {
    input.holdKey { it.keyJump }
    try {
        awaitClient("the player to jump", 50) { mc -> !checkNotNull(mc.player).onGround() }
    } finally {
        input.releaseKey { it.keyJump }
    }
    awaitClient("the player to land", 100) { mc ->
        val player = checkNotNull(mc.player)
        player.onGround() && player.blockPosition() == spot
    }
}

private fun GameTestScope.breakBlock(target: BlockPos) {
    aim(target)
    input.holdKey { it.keyAttack }
    try {
        awaitClient("the block at $target to break", 100) { mc ->
            checkNotNull(mc.level).getBlockState(target).isAir
        }
    } finally {
        input.releaseKey { it.keyAttack }
    }
    awaitServer("block ${target.x} ${target.y} ${target.z} minecraft:air")
}

private fun sides(center: BlockPos): List<BlockPos> =
    Direction.Plane.HORIZONTAL.map { center.relative(it) }

private fun surroundings(center: BlockPos): List<BlockPos> = buildList {
    for (side in sides(center)) {
        add(side)
        add(side.above())
    }
    add(center.above(2))
}
