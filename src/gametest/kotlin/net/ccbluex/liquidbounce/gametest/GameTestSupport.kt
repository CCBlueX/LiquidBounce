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
import net.ccbluex.gametest.harness.action.give
import net.ccbluex.liquidbounce.config.ConfigSystem
import net.ccbluex.liquidbounce.event.EventListener
import net.ccbluex.liquidbounce.event.events.PacketEvent
import net.ccbluex.liquidbounce.event.events.TransferOrigin
import net.ccbluex.liquidbounce.features.command.CommandManager
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.utils.client.world
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext
import net.minecraft.client.Minecraft
import net.minecraft.core.BlockPos
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.protocol.Packet
import net.minecraft.world.entity.EntityTypes
import net.minecraft.world.item.Item
import net.minecraft.world.level.block.Block
import net.minecraft.world.phys.Vec3
import org.apache.commons.lang3.function.FailableConsumer
import org.apache.commons.lang3.function.FailableFunction
import java.util.concurrent.atomic.AtomicInteger

inline fun ClientGameTestContext.onClient(
    block: FailableConsumer<Minecraft, RuntimeException>
) = runOnClient(block)

inline fun <T> ClientGameTestContext.fromClient(
    block: FailableFunction<Minecraft, T, RuntimeException>
): T = computeOnClient(block)

fun ClientGameTestContext.command(command: String) = onClient { CommandManager.execute(command) }

/** The suggestions for [input], a command with the prefix, completed at its end. */
fun ClientGameTestContext.suggest(input: String): List<String> = fromClient {
    CommandManager.autoComplete(input, input.length).get().list.map { it.text }
}

/** Runs [block], then turns [modules] off and puts their settings back. */
inline fun ClientGameTestContext.restoring(vararg modules: ClientModule, block: () -> Unit) {
    val saved = fromClient { modules.map { ConfigSystem.serializeValueGroup(it) } }
    try {
        block()
    } finally {
        onClient {
            for ((module, config) in modules.zip(saved)) {
                module.enabled = false
                ConfigSystem.deserializeValueGroup(module, config)
            }
        }
    }
}

fun ClientGameTestContext.playerPosition(): Vec3 = fromClient { checkNotNull(it.player).position() }

fun GameTestScope.stock(item: Item, count: Int = 64) {
    run("clear $playerName")
    val id = BuiltInRegistries.ITEM.getKey(item)
    run("give $playerName $id $count")
    awaitClient("$count of ${id.path}") { it.player?.inventory?.countItem(item) == count }
}

fun GameTestScope.shootsHusk(pos: Vec3, weapon: String = "bow", speed: Double = 0.0): Boolean {
    fun seesHusk() = world.entitiesForRendering().any { it.type == EntityTypes.HUSK && it.isAlive }

    run("clear $playerName")
    run("kill @e[type=husk]")
    awaitClient("the last husk to be gone") { !seesHusk() }

    val gliding = listOf("movement_speed", "follow_range", "air_drag_modifier", "friction_modifier")
        .joinToString { "{id:$it,base:0}" }
    run(
        "summon husk ${pos.x} ${pos.y} ${pos.z} " +
            "{Silent:1b,PersistenceRequired:1b,Health:1f,Motion:[${speed}d,0d,0d],attributes:[$gliding]}"
    )
    awaitClient("the husk") { seesHusk() }
    give("minecraft:$weapon")
    give("minecraft:arrow")

    return (1..80).any {
        ticks(1)
        client { !seesHusk() }
    }
}

fun GameTestScope.awaitBlocks(
    what: String,
    positions: Collection<BlockPos>,
    block: Block,
    timeout: Int = 400,
) {
    try {
        awaitClient(what, timeout) { mc ->
            val level = checkNotNull(mc.level)
            positions.all { level.getBlockState(it).block == block }
        }
    } catch (error: AssertionError) {
        val actual = client { mc -> positions.associateWith { mc.level?.getBlockState(it) } }
        throw AssertionError("$what: $actual", error)
    }
}

fun GameTestScope.checkAir(what: String, positions: Collection<BlockPos>) {
    val occupied = client { mc ->
        val level = checkNotNull(mc.level)
        positions.filter { !level.getBlockState(it).isAir }.associateWith { level.getBlockState(it) }
    }
    check(occupied.isEmpty()) { "$what: $occupied" }
}

fun GameTestScope.checkBlock(what: String, pos: BlockPos, block: Block) {
    val actual = client { mc -> checkNotNull(mc.level).getBlockState(pos) }
    check(actual.block == block) { "$what: $pos is $actual" }
}

fun countingPackets(
    predicate: (Packet<*>) -> Boolean,
    origin: TransferOrigin = TransferOrigin.OUTGOING,
    block: (AtomicInteger) -> Unit
) {
    val count = AtomicInteger()
    val listener = object : EventListener {}
    listener.on(PacketEvent::class.java) { event ->
        if (event.origin == origin && predicate(event.packet)) {
            count.incrementAndGet()
        }
    }.use { block(count) }
}
