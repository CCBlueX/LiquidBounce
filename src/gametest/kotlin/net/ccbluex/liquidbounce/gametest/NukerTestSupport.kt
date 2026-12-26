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
import net.ccbluex.liquidbounce.event.EventListener
import net.ccbluex.liquidbounce.event.events.PacketEvent
import net.ccbluex.liquidbounce.event.events.TransferOrigin
import net.ccbluex.liquidbounce.features.module.modules.world.nuker.ModuleNuker
import net.ccbluex.liquidbounce.features.module.modules.world.nuker.mode.InstantNukerMode
import net.ccbluex.liquidbounce.gametest.harness.configure
import net.ccbluex.liquidbounce.gametest.harness.setting
import net.minecraft.core.BlockPos
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket
import net.minecraft.network.protocol.game.ServerboundPunchPacket
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket
import net.minecraft.world.effect.MobEffects
import net.minecraft.world.item.Item
import net.minecraft.world.item.Items
import net.minecraft.world.level.block.Block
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

    override fun close() = hook.close()
}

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
    server: String = "Paper",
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
        "Server" to server,
        "Range" to range,
        "BlocksPerTick" to blocksPerTick,
        "BreakDamage" to 0.75f,
        "UseTool" to true,
        "MaxTicks" to maxTicks,
        "MaxPacketsPerTick" to maxPacketsPerTick,
    )
    val id = BuiltInRegistries.BLOCK.getKey(block).toString()
    client {
        ModuleNuker.setting<Any>("Blocks").deserializeFrom(publicGson, JsonArray().apply { add(id) })
    }
}

internal fun GameTestScope.placeNukerTargets(block: Block, positions: Collection<BlockPos>) {
    val id = BuiltInRegistries.BLOCK.getKey(block).toString()
    positions.forEach { setBlock(it, id) }
    positions.forEach { awaitServer("block ${it.x} ${it.y} ${it.z} $id") }
    awaitBlocks("the nuker target blocks", positions, block)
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

internal fun NukerTrace.actions(): List<Pair<NukerTraceEntry, ServerboundPlayerActionPacket>> =
    entries.mapNotNull { entry ->
        (entry.packet as? ServerboundPlayerActionPacket)?.let { entry to it }
    }

internal fun NukerTrace.actionStarts(): List<Pair<NukerTraceEntry, ServerboundPlayerActionPacket>> =
    actions().filter { (_, packet) -> packet.action == ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK }

internal fun NukerTrace.actionStops(): List<Pair<NukerTraceEntry, ServerboundPlayerActionPacket>> =
    actions().filter { (_, packet) -> packet.action == ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK }

internal fun NukerTrace.firstActionTick(): Int? = actions().firstOrNull()?.first?.tick

internal fun NukerTrace.actionsInTick(tick: Int): List<ServerboundPlayerActionPacket> =
    actions().filter { (entry, _) -> entry.tick == tick }.map { (_, packet) -> packet }

internal fun NukerTrace.carriedSlots(): List<Int> =
    entries.mapNotNull { (it.packet as? ServerboundSetCarriedItemPacket)?.slot }

internal fun GameTestScope.haste() {
    run("effect give $playerName minecraft:haste infinite 0")
    awaitClient("haste") { it.player?.hasEffect(MobEffects.HASTE) == true }
}

internal fun GameTestScope.diamondPick() {
    stock(Items.DIAMOND_PICKAXE, 1)
}

internal fun GameTestScope.giveSecondHotbarSlot(item: Item) {
    run("give $playerName ${BuiltInRegistries.ITEM.getKey(item)} 1")
    awaitClient("$item in the second hotbar slot") { mc ->
        checkNotNull(mc.player).inventory.getItem(1).item == item
    }
}
