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
import net.ccbluex.gametest.harness.action.fill
import net.ccbluex.liquidbounce.features.module.modules.world.ModuleAutoTool
import net.ccbluex.liquidbounce.features.module.modules.world.nuker.ModuleNuker
import net.ccbluex.liquidbounce.features.module.modules.world.nuker.mode.InstantNukerMode
import net.ccbluex.liquidbounce.gametest.harness.configure
import net.ccbluex.liquidbounce.gametest.harness.disable
import net.ccbluex.liquidbounce.gametest.harness.enable
import net.minecraft.core.BlockPos
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket
import net.minecraft.world.effect.MobEffects
import net.minecraft.world.level.block.Blocks

private const val NUKER_IRON_LOW_WAIT = 8
private const val NUKER_IRON_HIGH_WAIT = 12

class NukerGameTest : SingleplayerGameTest({
    context.restoring(ModuleNuker, ModuleAutoTool) { breaksSlowBlocksOneAtATime() }
    context.restoring(ModuleNuker, ModuleAutoTool) { breaksFastBlocksInOneTick() }
    context.restoring(ModuleNuker, ModuleAutoTool) { appliesServerBlockReach() }
    context.restoring(ModuleNuker, ModuleAutoTool) { breaksNearBlocksAfterLeavingStaleTarget() }
    context.restoring(ModuleNuker, ModuleAutoTool) { breaksInstantlyInCreative() }
    context.restoring(ModuleNuker, ModuleAutoTool) { obeysBreakDamage() }
    context.restoring(ModuleNuker, ModuleAutoTool) { skipsBeyondMaxTicksThenRecovers() }
    context.restoring(ModuleNuker, ModuleAutoTool) { limitsPacketsPerTick() }
    context.restoring(ModuleNuker, ModuleAutoTool) { limitsBlocksPerTick() }
    context.restoring(ModuleNuker, ModuleAutoTool) { switchesToToolAndRestores() }
    context.restoring(ModuleNuker, ModuleAutoTool) { switchesToolsWithinOneTick() }
    context.restoring(ModuleNuker, ModuleAutoTool) { refreshesToolDuringLongBreaks() }
    context.restoring(ModuleNuker, ModuleAutoTool) { skipsToolSwitchWhenDisabled() }
    context.restoring(ModuleNuker, ModuleAutoTool) { respectsRange() }
    context.restoring(ModuleNuker, ModuleAutoTool) { resetsOnDisable() }
    context.restoring(ModuleNuker, ModuleAutoTool) { usesFixedFatigueTable() }
})

private fun GameTestScope.breaksSlowBlocksOneAtATime() {
    prepareNukerArena()
    diamondPick()
    val targets = targetsAtOffsets(
        listOf(BlockPos(2, 0, 0), BlockPos(2, 0, 1), BlockPos(3, 0, 0))
    )
    placeNukerTargets(Blocks.STONE, targets)
    configureInstantNuker(Blocks.STONE, blocksPerTick = 10..10)
    val trace = NukerTrace()
    try {
        enable(ModuleNuker)
        awaitTracedAir(trace, targets)
        disable(ModuleNuker)
    } finally {
        trace.close()
    }
    awaitServerAir(targets)
    checkSingleInflightSequence(trace.actions(), targets)
}

private fun GameTestScope.breaksFastBlocksInOneTick() {
    prepareNukerArena()
    diamondPick()
    haste()
    val targets = targetsAtOffsets(
        listOf(BlockPos(2, 0, 0), BlockPos(2, 0, 1), BlockPos(3, 0, 0))
    )
    placeNukerTargets(Blocks.NETHERRACK, targets)
    configureInstantNuker(Blocks.NETHERRACK, blocksPerTick = 10..10)
    val trace = NukerTrace()
    try {
        enable(ModuleNuker)
        awaitTracedAir(trace, targets)
        disable(ModuleNuker)
    } finally {
        trace.close()
    }
    awaitServerAir(targets)
    val firstTick = trace.firstActionTick() ?: error("no action packet was sent")
    val batch = trace.actionsInTick(firstTick)
    val starts = batch.filter { it.action == ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK }
    val stops = batch.filter { it.action == ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK }
    check(starts.size == targets.size && stops.size == targets.size) {
        "first tick sent ${starts.size} starts and ${stops.size} stops for ${targets.size} blocks"
    }
    check(starts.map { it.pos }.toSet() == targets.toSet()) { "fast path missed a target" }
    check(stops.map { it.pos }.toSet() == targets.toSet()) { "fast path stopped the wrong blocks" }
}

private fun GameTestScope.appliesServerBlockReach() {
    prepareNukerArena()
    diamondPick()
    val corner = origin.offset(4, 0, 4)
    val far = origin.offset(5, 0, 5)
    placeNukerTargets(Blocks.STONE, listOf(corner, far))
    configureInstantNuker(Blocks.STONE, blocksPerTick = 10..10, range = 6.5f)
    val trace = NukerTrace()
    try {
        enable(ModuleNuker)
        awaitTracedAir(trace, listOf(corner), timeout = 60)
        disable(ModuleNuker)
    } finally {
        trace.close()
    }
    awaitServerAir(listOf(corner))
    checkBlock("the block beyond server reach", far, Blocks.STONE)
    check(trace.actions().none { it.second.pos == far }) { "sent a break packet for a block beyond server reach" }
}

private fun GameTestScope.breaksNearBlocksAfterLeavingStaleTarget() {
    prepareNukerArena()
    diamondPick()
    fill(origin.offset(1, 0, -3), origin.offset(6, 5, 3), "minecraft:stone")
    awaitClient("the stone cluster") { mc ->
        checkNotNull(mc.level).getBlockState(origin.offset(1, 0, 0)).block == Blocks.STONE
    }
    val old = origin.offset(1, 0, 0)
    val near = origin.offset(-7, 0, 0)
    placeNukerTargets(Blocks.STONE, listOf(near))
    run("effect give $playerName minecraft:mining_fatigue infinite 1")
    awaitClient("Mining Fatigue II") { mc ->
        mc.player?.getEffect(MobEffects.MINING_FATIGUE)?.amplifier == 1
    }
    configureInstantNuker(Blocks.STONE, blocksPerTick = 10..10, range = 20f, maxTicks = 0)
    val trace = NukerTrace()
    try {
        enable(ModuleNuker)
        traceUntil(trace, 20, "the stale target start") { trace.actionStarts().isNotEmpty() }
        check(trace.actionStarts().first().second.pos == old) {
            "expected $old to start first, got ${trace.actionStarts().first().second.pos}"
        }
        travel(origin.offset(-8, 0, 0))
        run("effect clear $playerName")
        awaitClient("the cleared fatigue") { mc -> mc.player?.getEffect(MobEffects.MINING_FATIGUE) == null }
        awaitTracedAir(trace, listOf(near), timeout = 200)
        disable(ModuleNuker)
    } finally {
        trace.close()
    }
    awaitServerAir(listOf(near))
}

private fun GameTestScope.breaksInstantlyInCreative() {
    prepareNukerArena()
    run("gamemode creative $playerName")
    awaitClient("creative mode") { it.player?.isCreative == true }
    val target = origin.offset(2, 0, 0)
    placeNukerTargets(Blocks.OBSIDIAN, listOf(target))
    configureInstantNuker(Blocks.OBSIDIAN, blocksPerTick = 10..10)
    val trace = NukerTrace()
    try {
        enable(ModuleNuker)
        awaitTracedAir(trace, listOf(target), timeout = 20)
        disable(ModuleNuker)
    } finally {
        trace.close()
    }
    awaitServerAir(listOf(target))
    val firstTick = trace.firstActionTick() ?: error("no action packet was sent")
    val batch = trace.actionsInTick(firstTick)
    val starts = batch.filter { it.action == ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK }
    val stops = batch.filter { it.action == ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK }
    check(starts.any { it.pos == target }) { "creative break did not start the obsidian" }
    check(stops.any { it.pos == target }) { "creative break did not stop the obsidian" }
}

private fun GameTestScope.obeysBreakDamage() {
    val low = breakDamageWait(0.7f)
    val high = breakDamageWait(1f)
    check(low in NUKER_IRON_LOW_WAIT - 2..NUKER_IRON_LOW_WAIT + 2) { "BreakDamage 0.7 waited $low ticks" }
    check(high in NUKER_IRON_HIGH_WAIT - 2..NUKER_IRON_HIGH_WAIT + 2) { "BreakDamage 1.0 waited $high ticks" }
    check(high - low >= 2) { "BreakDamage 1.0 ($high) did not wait longer than 0.7 ($low)" }
}

private fun GameTestScope.breakDamageWait(breakDamage: Float): Int {
    prepareNukerArena()
    diamondPick()
    val target = origin.offset(2, 0, 0)
    placeNukerTargets(Blocks.IRON_ORE, listOf(target))
    configureInstantNuker(Blocks.IRON_ORE, blocksPerTick = 10..10)
    configure(InstantNukerMode, "BreakDamage" to breakDamage)
    val trace = NukerTrace()
    try {
        enable(ModuleNuker)
        traceUntil(trace, 40, "the iron ore stop") { trace.actionStops().isNotEmpty() }
        disable(ModuleNuker)
    } finally {
        trace.close()
    }
    awaitServerAir(listOf(target))
    val start = trace.actionStarts().firstOrNull()?.first?.tick ?: error("no start packet")
    val stop = trace.actionStops().firstOrNull()?.first?.tick ?: error("no stop packet")
    return stop - start
}

