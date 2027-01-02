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

package net.ccbluex.liquidbounce.features.module.modules.world.nuker.mode

import net.ccbluex.liquidbounce.config.types.group.Mode
import net.ccbluex.liquidbounce.config.types.group.ModeValueGroup
import net.ccbluex.liquidbounce.event.tickHandler
import net.ccbluex.liquidbounce.event.waitTicks
import net.ccbluex.liquidbounce.features.module.modules.player.ModuleBlink
import net.ccbluex.liquidbounce.features.module.modules.world.ModuleAutoTool
import net.ccbluex.liquidbounce.features.module.modules.world.nuker.ModuleNuker
import net.ccbluex.liquidbounce.features.module.modules.world.nuker.ModuleNuker.areaMode
import net.ccbluex.liquidbounce.features.module.modules.world.nuker.ModuleNuker.ignoreOpenInventory
import net.ccbluex.liquidbounce.features.module.modules.world.nuker.ModuleNuker.mode
import net.ccbluex.liquidbounce.features.module.modules.world.nuker.ModuleNuker.swingMode
import net.ccbluex.liquidbounce.features.module.modules.world.nuker.ModuleNuker.wasTarget
import net.ccbluex.liquidbounce.utils.block.breakProgressPerTick
import net.ccbluex.liquidbounce.utils.client.SilentHotbar
import net.ccbluex.liquidbounce.utils.client.player
import net.ccbluex.liquidbounce.utils.client.world
import net.ccbluex.liquidbounce.utils.inventory.HotbarItemSlot
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.AABB
import kotlin.math.ceil
import kotlin.math.max

object InstantNukerMode : Mode("Instant") {

    override val parent: ModeValueGroup<Mode>
        get() = mode

    private val range by float("Range", 5f, 1f..50f)
    private val blocksPerTick by intRange("BlocksPerTick", 40..50, 1..200, aliases = listOf("BPS"))
    private val breakDamage by float("BreakDamage", 0.75f, 0.7f..1f)
    private val useTool by boolean("UseTool", true)
    private val maxTicks by int("MaxTicks", 60, 0..600)
    private val maxPacketsPerTick by int("MaxPacketsPerTick", 0, 0..500)

    private class InFlight(val pos: BlockPos, val direction: Direction, val dueTick: Int)

    private var ticks = 0
    private var inflight: InFlight? = null
    private val hopeless = HashMap<BlockPos, Int>()

    internal fun reset() {
        ticks = 0
        inflight = null
        hopeless.clear()
    }

    @Suppress("unused")
    private val tickHandler = tickHandler {
        while (true) {
            ticks++
            if (!ModuleBlink.running && (ignoreOpenInventory || mc.gui.screen() !is AbstractContainerScreen<*>)) {
                val current = inflight
                if (current == null) {
                    dispatch()
                } else {
                    finishInflight(current)
                }
            }
            waitTicks(1)
        }
    }

    private fun finishInflight(current: InFlight) {
        val state = world.getBlockState(current.pos)
        if (state.isAir) {
            inflight = null
            return
        }

        ensureTool(toolFor(state))

        if (ticks < current.dueTick) {
            return
        }

        if (!withinRange(current.pos)) {
            if (ticks - current.dueTick >= OUT_OF_RANGE_GRACE_TICKS) {
                inflight = null
            }
            return
        }

        action(ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK, current.pos, current.direction)
        inflight = null
    }

    private fun dispatch() {
        val targets = areaMode.activeMode.lookupTargets(range)
        if (targets.isEmpty()) {
            wasTarget = null
            return
        }

        val perBlock = if (swingMode.serverSwing) 3 else 2
        val budget = if (maxPacketsPerTick > 0) max(1, maxPacketsPerTick / perBlock) else Int.MAX_VALUE
        val (fast, slow) = scanTargets(targets, minOf(blocksPerTick.random(), budget))
        if (hopeless.size > HOPELESS_MAX) {
            hopeless.entries.removeIf { (_, until) -> ticks >= until }
        }
        if (fast.isNotEmpty()) {
            breakInOneTick(fast)
            return
        }
        slow?.let(::startOne)
    }

    private fun scanTargets(
        targets: List<Pair<BlockPos, BlockState>>,
        limit: Int,
    ): Pair<List<Pair<BlockPos, BlockState>>, Triple<BlockPos, BlockState, Float>?> {
        val fast = ArrayList<Pair<BlockPos, BlockState>>(limit)
        var slow: Triple<BlockPos, BlockState, Float>? = null
        var scanned = 0
        for ((pos, state) in targets) {
            if (!withinRange(pos)) {
                continue
            }
            if (scanned++ >= SCAN_CAP || (fast.size >= limit && slow != null)) {
                break
            }
            val delta = weigh(pos, state) ?: continue
            if (delta >= INSTANT_SHARE) {
                if (fast.size < limit) {
                    fast += pos to state
                }
            } else if (slow == null || delta > slow.third) {
                slow = Triple(pos, state, delta)
            }
        }
        return fast to slow
    }

    private fun weigh(pos: BlockPos, state: BlockState): Float? {
        if (player.isCreative) {
            return 1f
        }

        if (hopeless[pos]?.let { ticks < it } == true) {
            return null
        }

        val delta = state.breakProgressPerTick(pos, toolFor(state)?.itemStack)
        if (delta <= 0f) {
            return null
        }

        if (maxTicks > 0 && ceil(1.0 / delta).toInt() > maxTicks) {
            hopeless[pos] = ticks + HOPELESS_TTL_TICKS
            return null
        }

        return delta
    }

    private fun startOne(next: Triple<BlockPos, BlockState, Float>) {
        val (pos, state, delta) = next
        ensureTool(toolFor(state))
        action(ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK, pos, Direction.DOWN)
        swingMode.attackSwing()
        wasTarget = pos
        inflight = InFlight(pos, Direction.DOWN, ticks + max(1, ceil(breakDamage / delta).toInt()))
    }

    private fun breakInOneTick(blocks: List<Pair<BlockPos, BlockState>>) {
        for (group in blocks.groupBy { toolFor(it.second)?.inventorySlot }.values) {
            ensureTool(toolFor(group.first().second))
            for ((pos, _) in group) {
                action(ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK, pos, Direction.DOWN)
                swingMode.attackSwing()
                action(ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK, pos, Direction.DOWN)
                wasTarget = pos
            }
        }
    }

    private fun action(action: ServerboundPlayerActionPacket.Action, pos: BlockPos, direction: Direction) {
        interaction.startPrediction(world) { sequence ->
            ServerboundPlayerActionPacket(action, pos, direction, sequence)
        }
    }

    private fun toolFor(state: BlockState): HotbarItemSlot? =
        if (useTool) ModuleAutoTool.toolSelector.activeMode.getTool(state) else null

    private fun ensureTool(slot: HotbarItemSlot?) {
        if (slot == null) {
            return
        }
        SilentHotbar.selectSlotSilently(ModuleNuker, slot, TOOL_HOLD_TICKS)
        interaction.ensureHasSentCarriedItem()
    }

    private fun withinRange(pos: BlockPos): Boolean {
        val reach = player.blockInteractionRange() + 1.0
        return AABB(pos).distanceToSqr(player.eyePosition) < reach * reach
    }

    private const val INSTANT_SHARE = 0.7f
    private const val HOPELESS_TTL_TICKS = 40
    private const val HOPELESS_MAX = 512
    private const val SCAN_CAP = 240
    private const val TOOL_HOLD_TICKS = 40
    private const val OUT_OF_RANGE_GRACE_TICKS = 40

}
