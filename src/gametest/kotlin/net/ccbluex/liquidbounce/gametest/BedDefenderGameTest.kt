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
@file:Suppress("TooManyFunctions")
package net.ccbluex.liquidbounce.gametest

import net.ccbluex.gametest.harness.GameTestScope
import net.ccbluex.gametest.harness.SingleplayerGameTest
import net.ccbluex.gametest.harness.action.awaitServer
import net.ccbluex.gametest.harness.action.setBlock
import net.ccbluex.gametest.harness.action.summon
import net.ccbluex.liquidbounce.features.module.modules.world.ModuleBedDefender
import net.ccbluex.liquidbounce.gametest.harness.configure
import net.ccbluex.liquidbounce.gametest.harness.disable
import net.ccbluex.liquidbounce.gametest.harness.enable
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.entity.decoration.ArmorStand
import net.minecraft.world.item.Items
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.phys.AABB

private const val SETTLE_TICKS = 10
private const val NO_SNEAK_TICKS = 80
private const val POLL_TICKS = 5
private const val STABLE_LIMIT = 20

class BedDefenderGameTest : SingleplayerGameTest({
    run("gamemode survival $playerName")
    context.restoring(ModuleBedDefender) { coversBed(origin.offset(4, 0, 0)) }
    context.restoring(ModuleBedDefender) { coversBed(origin.offset(20, 0, 0), Direction.NORTH) }
    context.restoring(ModuleBedDefender) { coversTwoLayers(origin.offset(4, 0, 20)) }
    context.restoring(ModuleBedDefender) { waitsForSneak(origin.offset(-14, 0, 0)) }
    context.restoring(ModuleBedDefender) { occupiedTarget(origin.offset(-30, 0, 0)) }
    context.restoring(ModuleBedDefender) { farFaceBehindBed(origin.offset(-30, 0, 12)) }
    context.restoring(ModuleBedDefender) { clickPointBeyondReach(origin.offset(-30, 0, 24)) }
})

private fun GameTestScope.coversBed(foot: BlockPos, facing: Direction = Direction.EAST) {
    val stand = foot.relative(Direction.SOUTH, if (facing.axis == Direction.Axis.X) 3 else 2)
    prepare(stand)
    placeBed(foot, facing)
    val layer = bedLayer(foot, facing)
    enable(ModuleBedDefender)
    awaitBlocks("the blocks around the bed", layer, Blocks.STONE)
    ticks(SETTLE_TICKS)
    awaitBlocks("the blocks around the bed", layer, Blocks.STONE)
    check(client { ModuleBedDefender.enabled }) { "BedDefender stopped after covering the bed" }
    checkBed(foot, facing)
    disable(ModuleBedDefender)
}

private fun GameTestScope.coversTwoLayers(foot: BlockPos) {
    configure(ModuleBedDefender, "MaxLayers" to "2")
    prepare(foot.relative(Direction.SOUTH, 3))
    placeBed(foot)
    val layers = bedLayer(foot) + secondBedLayer(foot)
    enable(ModuleBedDefender)
    val lap = listOf(
        foot.relative(Direction.SOUTH, 3),
        foot.relative(Direction.EAST, 4),
        foot.relative(Direction.NORTH, 3),
        foot.relative(Direction.WEST, 3),
    )
    for (stand in lap) {
        travel(stand)
        awaitPlacementSettled(layers)
    }
    ticks(SETTLE_TICKS)
    awaitBlocks("both layers around the bed", layers, Blocks.STONE)
    check(client { ModuleBedDefender.enabled }) { "BedDefender stopped after covering two layers" }
    checkBed(foot)
    disable(ModuleBedDefender)
}

private fun GameTestScope.awaitPlacementSettled(layers: List<BlockPos>) {
    var last = -1
    var stable = 0
    var waited = 0
    while (waited < 400) {
        val placed = client { mc ->
            val level = checkNotNull(mc.level)
            layers.count { level.getBlockState(it).block == Blocks.STONE }
        }
        if (placed == layers.size) return
        if (placed == last) {
            stable += POLL_TICKS
            if (stable >= STABLE_LIMIT) return
        } else {
            last = placed
            stable = 0
        }
        ticks(POLL_TICKS)
        waited += POLL_TICKS
    }
}

private fun GameTestScope.waitsForSneak(foot: BlockPos) {
    prepare(foot.relative(Direction.SOUTH, 3))
    placeBed(foot)
    configure(ModuleBedDefender, "RequiresSneak" to true)
    val layer = bedLayer(foot)
    enable(ModuleBedDefender)
    ticks(NO_SNEAK_TICKS)
    checkAir("the bed layer without sneaking", layer)
    input.holdKey { it.keyShift }
    try {
        awaitBlocks("the bed layer while sneaking", layer, Blocks.STONE)
    } finally {
        input.releaseKey { it.keyShift }
    }
    ticks(SETTLE_TICKS)
    awaitBlocks("the bed layer after letting go", layer, Blocks.STONE)
    checkBed(foot)
    disable(ModuleBedDefender)
}

private fun GameTestScope.occupiedTarget(foot: BlockPos) {
    prepare(foot.relative(Direction.SOUTH, 3))
    placeBed(foot)
    val blocked = foot.west()
    summon("minecraft:armor_stand", blocked, "{Marker:0b}")
    awaitClient("the armor stand at $blocked", 100) { mc ->
        mc.level?.getEntities(null, AABB(blocked))?.any { it is ArmorStand } == true
    }
    val layer = bedLayer(foot)
    enable(ModuleBedDefender)
    awaitBlocks("the blocks around the bed", layer - blocked, Blocks.STONE)
    ticks(SETTLE_TICKS)
    checkAir("the block occupied by the armor stand", listOf(blocked))
    run("kill @e[type=minecraft:armor_stand,x=${blocked.x},y=${blocked.y},z=${blocked.z},distance=..2]")
    awaitClient("the armor stand to be gone", 100) { mc ->
        mc.level?.getEntities(null, AABB(blocked))?.none { it is ArmorStand } == true
    }
    awaitBlocks("the freed block", layer, Blocks.STONE)
    check(client { ModuleBedDefender.enabled }) { "BedDefender stopped while a target was occupied" }
}

private fun GameTestScope.farFaceBehindBed(foot: BlockPos) {
    prepare(foot.relative(Direction.SOUTH, 2))
    placeBed(foot)
    val ground = foot.east().north().below()
    setBlock(ground, "minecraft:air")
    awaitServer("block ${ground.x} ${ground.y} ${ground.z} minecraft:air")
    enable(ModuleBedDefender)
    awaitBlocks("the blocks around the bed", bedLayer(foot), Blocks.STONE)
    check(client { ModuleBedDefender.enabled }) { "BedDefender stopped while covering the far face" }
}

private fun GameTestScope.clickPointBeyondReach(foot: BlockPos) {
    travel(foot.relative(Direction.WEST, 3))
    stock(Items.STONE)
    placeBed(foot)
    configure(ModuleBedDefender, "MaxLayers" to "2")
    enable(ModuleBedDefender)
    awaitBlocks("the inner layer around the bed", bedLayer(foot) - foot.east(2), Blocks.STONE)
    awaitBlocks("the outer layer next to the player", secondBedLayer(foot).take(4), Blocks.STONE)
}

private fun GameTestScope.prepare(stand: BlockPos) {
    travel(stand, 180f)
    stock(Items.STONE)
}

private fun GameTestScope.placeBed(foot: BlockPos, facing: Direction = Direction.EAST) {
    val facingName = facing.name.lowercase()
    setBlock(foot, "minecraft:red_bed[part=foot,facing=$facingName]")
    setBlock(foot.relative(facing), "minecraft:red_bed[part=head,facing=$facingName]")
    checkBed(foot, facing)
}

private fun GameTestScope.checkBed(foot: BlockPos, facing: Direction = Direction.EAST) {
    val facingName = facing.name.lowercase()
    val head = foot.relative(facing)
    awaitServer("block ${foot.x} ${foot.y} ${foot.z} minecraft:red_bed[part=foot,facing=$facingName]")
    awaitServer("block ${head.x} ${head.y} ${head.z} minecraft:red_bed[part=head,facing=$facingName]")
}

private fun secondBedLayer(foot: BlockPos): List<BlockPos> {
    val head = foot.east()
    return listOf(
        foot.west(2), foot.west().above(), foot.west().south(), foot.west().north(),
        foot.above(2), foot.above().south(), foot.above().north(),
        foot.south(2), foot.north(2),
        head.east(2), head.east().above(), head.east().south(), head.east().north(),
        head.above(2), head.above().south(), head.above().north(),
        head.south(2), head.north(2),
    )
}

private fun bedLayer(foot: BlockPos, facing: Direction = Direction.EAST): List<BlockPos> {
    val head = foot.relative(facing)
    val bedDirection = facing.opposite
    val left: Direction
    val right: Direction
    if (bedDirection.axis == Direction.Axis.X) {
        left = Direction.SOUTH
        right = Direction.NORTH
    } else {
        left = Direction.WEST
        right = Direction.EAST
    }
    return listOf(
        foot.relative(bedDirection), foot.above(), foot.relative(left), foot.relative(right),
        head.relative(facing), head.above(), head.relative(left), head.relative(right),
    )
}
