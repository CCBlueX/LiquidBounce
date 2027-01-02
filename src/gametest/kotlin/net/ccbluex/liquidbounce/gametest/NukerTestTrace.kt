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
import net.ccbluex.gametest.harness.action.awaitServer
import net.ccbluex.liquidbounce.event.EventListener
import net.ccbluex.liquidbounce.event.events.PacketEvent
import net.ccbluex.liquidbounce.event.events.TransferOrigin
import net.minecraft.core.BlockPos
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket
import net.minecraft.network.protocol.game.ServerboundPunchPacket
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket
import java.util.concurrent.CopyOnWriteArrayList

internal const val NUKER_WAIT_TICKS = 120

internal data class NukerTraceEntry(val tick: Int, val packet: Packet<*>)

internal class NukerTrace : AutoCloseable {
    private var tick = 0
    private val listener = object : EventListener {}
    internal val entries = CopyOnWriteArrayList<NukerTraceEntry>()
    private val hook = listener.on(PacketEvent::class.java) { event ->
        if (event.origin != TransferOrigin.OUTGOING) {
            return@on
        }
        when (event.packet) {
            is ServerboundPlayerActionPacket,
            is ServerboundSetCarriedItemPacket,
            is ServerboundPunchPacket -> entries += NukerTraceEntry(tick, event.packet)
            else -> Unit
        }
    }

    fun advance() {
        tick++
    }

    fun actions(): List<Pair<NukerTraceEntry, ServerboundPlayerActionPacket>> =
        entries.mapNotNull { entry ->
            (entry.packet as? ServerboundPlayerActionPacket)?.let { entry to it }
        }

    fun actionStarts(): List<Pair<NukerTraceEntry, ServerboundPlayerActionPacket>> =
        actions().filter { (_, packet) -> packet.action == ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK }

    fun actionStops(): List<Pair<NukerTraceEntry, ServerboundPlayerActionPacket>> =
        actions().filter { (_, packet) -> packet.action == ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK }

    fun firstActionTick(): Int? = actions().firstOrNull()?.first?.tick

    fun actionsInTick(tick: Int): List<ServerboundPlayerActionPacket> =
        actions().filter { (entry, _) -> entry.tick == tick }.map { (_, packet) -> packet }

    fun carriedSlots(): List<Int> =
        entries.mapNotNull { (it.packet as? ServerboundSetCarriedItemPacket)?.slot }

    override fun close() = hook.close()
}

internal fun GameTestScope.traceTicks(trace: NukerTrace, count: Int) {
    repeat(count) {
        trace.advance()
        ticks(1)
    }
}

internal fun GameTestScope.traceUntil(trace: NukerTrace, timeout: Int, what: String, condition: () -> Boolean) {
    repeat(timeout) {
        if (condition()) {
            return
        }
        trace.advance()
        ticks(1)
    }
    error("Timed out waiting for $what")
}

internal fun GameTestScope.targetsBroken(positions: Collection<BlockPos>): Boolean = client { mc ->
    val level = checkNotNull(mc.level)
    positions.all { level.getBlockState(it).isAir }
}

internal fun GameTestScope.awaitTracedAir(
    trace: NukerTrace,
    positions: Collection<BlockPos>,
    timeout: Int = NUKER_WAIT_TICKS,
) {
    traceUntil(trace, timeout, "targets $positions to break") { targetsBroken(positions) }
}

internal fun GameTestScope.awaitServerAir(positions: Collection<BlockPos>) {
    positions.forEach { awaitServer("block ${it.x} ${it.y} ${it.z} minecraft:air", NUKER_WAIT_TICKS) }
}
