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
import net.ccbluex.gametest.harness.action.awaitServer
import net.ccbluex.gametest.harness.action.fill
import net.ccbluex.gametest.harness.action.setBlock
import net.ccbluex.liquidbounce.config.gson.publicGson
import net.ccbluex.liquidbounce.features.module.modules.world.nuker.ModuleNuker
import net.ccbluex.liquidbounce.features.module.modules.world.nuker.mode.InstantNukerMode
import net.ccbluex.liquidbounce.gametest.harness.configure
import net.ccbluex.liquidbounce.gametest.harness.setting
import net.minecraft.core.BlockPos
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.world.effect.MobEffects
import net.minecraft.world.item.Item
import net.minecraft.world.item.Items
import net.minecraft.world.level.block.Block

internal fun GameTestScope.prepareNukerArena() {
    run("gamemode survival $playerName")
    run("effect clear $playerName")
    run("clear $playerName")
    fill(origin.offset(-8, -4, -8), origin.offset(8, -1, 8), "minecraft:bedrock")
    fill(origin.offset(-8, 0, -8), origin.offset(8, 5, 8), "minecraft:air")
    travel(origin)
    awaitClient("the player on the arena floor", 60) { mc ->
        val player = checkNotNull(mc.player)
        player.onGround() && player.blockPosition() == origin
    }
}

internal fun GameTestScope.targetsAtOffsets(offsets: List<BlockPos>): List<BlockPos> =
    offsets.map { origin.offset(it.x, it.y, it.z) }

internal fun GameTestScope.configureInstantNuker(
    block: Block,
    blocksPerTick: IntRange = 10..10,
    range: Float = 5f,
    maxTicks: Int = 60,
    maxPacketsPerTick: Int = 0,
) = configureInstantNuker(listOf(block), blocksPerTick, range, maxTicks, maxPacketsPerTick)

internal fun GameTestScope.configureInstantNuker(
    blocks: Collection<Block>,
    blocksPerTick: IntRange = 10..10,
    range: Float = 5f,
    maxTicks: Int = 60,
    maxPacketsPerTick: Int = 0,
) {
    configure(
        ModuleNuker,
        "Mode" to "Instant",
        "AreaMode" to "Sphere",
        "Filter" to "Whitelist",
    )
    configure(
        InstantNukerMode,
        "Range" to range,
        "BlocksPerTick" to blocksPerTick,
        "BreakDamage" to 0.75f,
        "UseTool" to true,
        "MaxTicks" to maxTicks,
        "MaxPacketsPerTick" to maxPacketsPerTick,
    )
    val ids = blocks.map { BuiltInRegistries.BLOCK.getKey(it).toString() }
    client {
        ModuleNuker.setting<Any>("Blocks").deserializeFrom(publicGson, JsonArray().apply { ids.forEach(::add) })
    }
}

internal fun GameTestScope.placeNukerTargets(block: Block, positions: Collection<BlockPos>) {
    val id = BuiltInRegistries.BLOCK.getKey(block).toString()
    positions.forEach { setBlock(it, id) }
    positions.forEach { awaitServer("block ${it.x} ${it.y} ${it.z} $id") }
    awaitBlocks("the nuker target blocks", positions, block)
}

internal fun GameTestScope.haste() {
    run("effect give $playerName minecraft:haste infinite 0")
    awaitClient("haste") { it.player?.hasEffect(MobEffects.HASTE) == true }
}

internal fun GameTestScope.diamondPick() {
    stock(Items.DIAMOND_PICKAXE, 1)
}

internal fun GameTestScope.giveSecondHotbarSlot(item: Item) = giveHotbarItem(item, 1)

internal fun GameTestScope.giveHotbarItem(item: Item, slot: Int) {
    run("give $playerName ${BuiltInRegistries.ITEM.getKey(item)} 1")
    awaitClient("$item in hotbar slot $slot") { mc ->
        checkNotNull(mc.player).inventory.getItem(slot).item == item
    }
}
