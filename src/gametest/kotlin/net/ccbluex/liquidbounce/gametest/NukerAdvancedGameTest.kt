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
import net.ccbluex.liquidbounce.features.module.modules.world.nuker.ModuleNuker
import net.ccbluex.liquidbounce.features.module.modules.world.nuker.mode.InstantNukerMode
import net.ccbluex.liquidbounce.gametest.harness.configure
import net.ccbluex.liquidbounce.gametest.harness.disable
import net.ccbluex.liquidbounce.gametest.harness.enable
import net.ccbluex.liquidbounce.utils.client.SilentHotbar
import net.minecraft.core.BlockPos
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket
import net.minecraft.world.effect.MobEffects
import net.minecraft.world.item.Items
import net.minecraft.world.level.block.Blocks
private const val NUKER_FATIGUE_LOW = 30
private const val NUKER_FATIGUE_HIGH = 70
private const val NUKER_PACKET_LIMIT = 6


internal fun GameTestScope.refreshesToolDuringLongBreaks() {
    prepareNukerArena()
    stock(Items.STICK, 1)
    giveSecondHotbarSlot(Items.DIAMOND_PICKAXE)
    val target = origin.offset(2, 0, 0)
    placeNukerTargets(Blocks.OBSIDIAN, listOf(target))
    configureInstantNuker(Blocks.OBSIDIAN, blocksPerTick = 10..10, maxTicks = 0)
    val trace = NukerTrace()
    try {
        enable(ModuleNuker)
        traceUntil(trace, 200, "the long obsidian stop") { trace.actionStops().isNotEmpty() }
        disable(ModuleNuker)
    } finally {
        trace.close()
    }
    awaitServerAir(listOf(target))
    val start = trace.actionStarts().firstOrNull()?.first?.tick ?: error("no start packet")
    val stop = trace.actionStops().firstOrNull()?.first?.tick ?: error("no stop packet")
    check(stop - start >= 100) { "obsidian stopped after only ${stop - start} ticks" }
}

internal fun GameTestScope.skipsBeyondMaxTicksThenRecovers() {
    prepareNukerArena()
    diamondPick()
    val target = origin.offset(2, 0, 0)
    placeNukerTargets(Blocks.OBSIDIAN, listOf(target))
    configureInstantNuker(Blocks.OBSIDIAN, blocksPerTick = 10..10, maxTicks = 20)
    val trace = NukerTrace()
    try {
        enable(ModuleNuker)
        traceTicks(trace, 50)
        check(trace.actionStarts().isEmpty()) { "started a block that takes longer than MaxTicks" }
        checkBlock("the skipped obsidian", target, Blocks.OBSIDIAN)
        configure(InstantNukerMode, "MaxTicks" to 0)
        awaitTracedAir(trace, listOf(target), timeout = 320)
        disable(ModuleNuker)
    } finally {
        trace.close()
    }
    awaitServerAir(listOf(target))
    check(trace.actionStarts().isNotEmpty()) { "the obsidian was never started after lifting MaxTicks" }
}

internal fun GameTestScope.limitsPacketsPerTick() {
    prepareNukerArena()
    diamondPick()
    haste()
    val targets = targetsAtOffsets(
        listOf(BlockPos(2, 0, 0), BlockPos(2, 0, 1), BlockPos(3, 0, 0), BlockPos(3, 0, 1))
    )
    placeNukerTargets(Blocks.NETHERRACK, targets)
    configureInstantNuker(
        Blocks.NETHERRACK,
        blocksPerTick = 8..8,
        maxPacketsPerTick = NUKER_PACKET_LIMIT,
    )
    val trace = NukerTrace()
    try {
        enable(ModuleNuker)
        awaitTracedAir(trace, targets, timeout = 100)
        disable(ModuleNuker)
    } finally {
        trace.close()
    }
    awaitServerAir(targets)
    val perTick = trace.entries.groupingBy { it.tick }.eachCount()
    check(perTick.values.maxOrNull() ?: 0 <= NUKER_PACKET_LIMIT) {
        "packet budget exceeded: $perTick"
    }
    val firstTick = trace.firstActionTick() ?: error("no action packet was sent")
    val batch = trace.actionsInTick(firstTick)
    val starts = batch.count { it.action == ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK }
    val stops = batch.count { it.action == ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK }
    check(starts == 2 && stops == 2) { "first tick sent $starts starts and $stops stops for a budget of 2 blocks" }
    check(trace.actionStarts().map { it.first.tick }.toSet().size >= 2) {
        "the whole batch went out in one tick despite MaxPacketsPerTick"
    }
}

internal fun GameTestScope.limitsBlocksPerTick() {
    prepareNukerArena()
    diamondPick()
    haste()
    val targets = targetsAtOffsets(
        listOf(BlockPos(2, 0, 0), BlockPos(2, 0, 1), BlockPos(3, 0, 0))
    )
    placeNukerTargets(Blocks.NETHERRACK, targets)
    configureInstantNuker(Blocks.NETHERRACK, blocksPerTick = 1..1)
    val trace = NukerTrace()
    try {
        enable(ModuleNuker)
        awaitTracedAir(trace, targets, timeout = 80)
        disable(ModuleNuker)
    } finally {
        trace.close()
    }
    awaitServerAir(targets)
    val starts = trace.actionStarts()
    val perTick = starts.groupingBy { it.first.tick }.eachCount()
    check((perTick.values.maxOrNull() ?: 0) <= 1) { "BlocksPerTick=1 sent more than one start in a tick: $perTick" }
    check(starts.map { it.second.pos }.toSet().containsAll(targets)) { "not every target was started" }
    check(perTick.size >= targets.size) {
        "BlocksPerTick=1 finished in ${perTick.size} ticks for ${targets.size} blocks"
    }
}

internal fun GameTestScope.switchesToolsWithinOneTick() {
    prepareNukerArena()
    stock(Items.STICK, 1)
    giveSecondHotbarSlot(Items.DIAMOND_PICKAXE)
    giveHotbarItem(Items.DIAMOND_SHOVEL, 2)
    run("effect give $playerName minecraft:haste infinite 5")
    awaitClient("haste") { it.player?.hasEffect(MobEffects.HASTE) == true }
    val netherrack = origin.offset(2, 0, 0)
    val dirt = origin.offset(2, 0, 1)
    placeNukerTargets(Blocks.NETHERRACK, listOf(netherrack))
    placeNukerTargets(Blocks.DIRT, listOf(dirt))
    configureInstantNuker(listOf(Blocks.NETHERRACK, Blocks.DIRT), blocksPerTick = 10..10)
    val trace = NukerTrace()
    try {
        enable(ModuleNuker)
        awaitTracedAir(trace, listOf(netherrack, dirt), timeout = 60)
        disable(ModuleNuker)
    } finally {
        trace.close()
    }
    awaitServerAir(listOf(netherrack, dirt))
    val firstTick = trace.firstActionTick() ?: error("no action packet was sent")
    val batch = trace.entries.filter { it.tick == firstTick }
    var carried: Int? = null
    val tools = mutableSetOf<Int>()
    for ((_, packet) in batch) {
        when (packet) {
            is ServerboundSetCarriedItemPacket -> carried = packet.slot
            is ServerboundPlayerActionPacket -> {
                if (packet.action != ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK) {
                    continue
                }
                val expected = if (packet.pos == netherrack) 1 else 2
                check(carried == expected) { "started ${packet.pos} with carried slot $carried instead of $expected" }
                tools += expected
            }
        }
    }
    check(tools == setOf(1, 2)) { "both tool groups were not started in the first tick, saw $tools" }
}

internal fun GameTestScope.switchesToToolAndRestores() {
    prepareNukerArena()
    stock(Items.STICK, 1)
    giveSecondHotbarSlot(Items.DIAMOND_PICKAXE)
    val target = origin.offset(2, 0, 0)
    placeNukerTargets(Blocks.STONE, listOf(target))
    configureInstantNuker(Blocks.STONE, blocksPerTick = 10..10, maxTicks = 60)
    val trace = NukerTrace()
    try {
        enable(ModuleNuker)
        awaitTracedAir(trace, listOf(target), timeout = 60)
        disable(ModuleNuker)
    } finally {
        trace.close()
    }
    awaitServerAir(listOf(target))
    check(trace.carriedSlots().contains(1)) { "the pickaxe in slot 1 was never selected, ${trace.carriedSlots()}" }
    check(!client { SilentHotbar.isSlotModified() }) { "SilentHotbar stayed modified after disabling Nuker" }
}

internal fun GameTestScope.skipsToolSwitchWhenDisabled() {
    prepareNukerArena()
    stock(Items.STICK, 1)
    giveSecondHotbarSlot(Items.DIAMOND_PICKAXE)
    val target = origin.offset(2, 0, 0)
    placeNukerTargets(Blocks.STONE, listOf(target))
    configureInstantNuker(Blocks.STONE, blocksPerTick = 10..10, maxTicks = 60)
    configure(InstantNukerMode, "UseTool" to false)
    val trace = NukerTrace()
    try {
        enable(ModuleNuker)
        traceTicks(trace, 30)
        disable(ModuleNuker)
    } finally {
        trace.close()
    }
    check(trace.actions().isEmpty()) { "UseTool=false still sent break packets" }
    check(trace.carriedSlots().isEmpty()) { "UseTool=false still changed the held slot" }
    checkBlock("the untouched stone", target, Blocks.STONE)
}

internal fun GameTestScope.respectsRange() {
    prepareNukerArena()
    diamondPick()
    val inside = origin.offset(2, 0, 0)
    val outside = origin.offset(5, 0, 0)
    placeNukerTargets(Blocks.STONE, listOf(inside, outside))
    configureInstantNuker(Blocks.STONE, blocksPerTick = 10..10, range = 3f)
    val narrow = NukerTrace()
    try {
        enable(ModuleNuker)
        awaitTracedAir(narrow, listOf(inside), timeout = 60)
        disable(ModuleNuker)
    } finally {
        narrow.close()
    }
    awaitServerAir(listOf(inside))
    checkBlock("the block outside Range=3", outside, Blocks.STONE)

    configureInstantNuker(Blocks.STONE, blocksPerTick = 10..10, range = 6f)
    val wide = NukerTrace()
    try {
        enable(ModuleNuker)
        awaitTracedAir(wide, listOf(outside), timeout = 60)
        disable(ModuleNuker)
    } finally {
        wide.close()
    }
    awaitServerAir(listOf(outside))
}

internal fun GameTestScope.resetsOnDisable() {
    prepareNukerArena()
    diamondPick()
    val old = origin.offset(2, 0, 0)
    placeNukerTargets(Blocks.IRON_ORE, listOf(old))
    configureInstantNuker(Blocks.IRON_ORE, blocksPerTick = 10..10)
    val first = NukerTrace()
    try {
        enable(ModuleNuker)
        traceUntil(first, 20, "the first iron ore start") { first.actionStarts().isNotEmpty() }
        traceTicks(first, 2)
        disable(ModuleNuker)
        traceTicks(first, 20)
    } finally {
        first.close()
    }
    check(first.actionStops().isEmpty()) { "a stop packet went out after disabling" }
    checkBlock("the ore after disabling", old, Blocks.IRON_ORE)

    val next = origin.offset(-2, 0, 0)
    placeNukerTargets(Blocks.STONE, listOf(next))
    configureInstantNuker(Blocks.STONE, blocksPerTick = 10..10)
    val second = NukerTrace()
    try {
        enable(ModuleNuker)
        awaitTracedAir(second, listOf(next), timeout = 60)
        disable(ModuleNuker)
    } finally {
        second.close()
    }
    awaitServerAir(listOf(next))
    checkBlock("the old ore after re-enabling", old, Blocks.IRON_ORE)
    check(second.actionStops().none { it.second.pos == old }) { "the stale in-flight block was stopped" }
}

internal fun GameTestScope.usesFixedFatigueTable() {
    prepareNukerArena()
    diamondPick()
    val target = origin.offset(2, 0, 0)
    placeNukerTargets(Blocks.NETHERRACK, listOf(target))
    configureInstantNuker(Blocks.NETHERRACK, blocksPerTick = 10..10, maxTicks = 100)
    run("effect give $playerName minecraft:mining_fatigue infinite 2")
    awaitClient("Mining Fatigue III") { mc ->
        mc.player?.getEffect(MobEffects.MINING_FATIGUE)?.amplifier == 2
    }
    val trace = NukerTrace()
    try {
        enable(ModuleNuker)
        awaitTracedAir(trace, listOf(target), timeout = 120)
        disable(ModuleNuker)
    } finally {
        trace.close()
        run("effect clear $playerName")
    }
    awaitServerAir(listOf(target))
    val start = trace.actionStarts().firstOrNull()?.first?.tick ?: error("no start packet")
    val stop = trace.actionStops().firstOrNull()?.first?.tick ?: error("no stop packet")
    check(stop - start in NUKER_FATIGUE_LOW..NUKER_FATIGUE_HIGH) {
        "Mining Fatigue III took ${stop - start} ticks"
    }
}

internal fun checkSingleInflightSequence(
    actions: List<Pair<NukerTraceEntry, ServerboundPlayerActionPacket>>,
    targets: List<BlockPos>,
) {
    val starts = actions.filter { it.second.action == ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK }
    val stops = actions.filter { it.second.action == ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK }
    val startTicks = targets.associateWith { pos ->
        starts.firstOrNull { it.second.pos == pos }?.first?.tick ?: error("$pos was never started")
    }
    val stopTicks = targets.associateWith { pos ->
        stops.firstOrNull { it.second.pos == pos }?.first?.tick ?: error("$pos was never stopped")
    }
    val ordered = targets.sortedBy { startTicks.getValue(it) }
    for ((left, right) in ordered.zipWithNext()) {
        check(stopTicks.getValue(left) <= startTicks.getValue(right)) {
            "started $right at ${startTicks[right]} before stopping $left at ${stopTicks[left]}"
        }
    }
    for (pos in ordered) {
        val wait = stopTicks.getValue(pos) - startTicks.getValue(pos)
        check(wait in 4..7) { "stone at $pos waited $wait ticks before stop" }
    }
}
