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

import com.google.gson.Gson
import com.google.gson.JsonArray
import net.ccbluex.liquidbounce.config.ConfigSystem
import net.ccbluex.liquidbounce.config.types.Value
import net.ccbluex.liquidbounce.config.types.group.ModeValueGroup
import net.ccbluex.liquidbounce.config.types.group.ValueGroup
import net.ccbluex.liquidbounce.config.types.list.MultiChoiceListValue
import net.ccbluex.liquidbounce.event.EventListener
import net.ccbluex.liquidbounce.event.events.PacketEvent
import net.ccbluex.liquidbounce.event.events.TransferOrigin
import net.ccbluex.liquidbounce.features.command.CommandManager
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext
import net.minecraft.client.Minecraft
import net.minecraft.network.protocol.Packet
import net.minecraft.server.MinecraftServer
import net.minecraft.world.phys.Vec3
import org.apache.commons.lang3.function.FailableConsumer
import org.apache.commons.lang3.function.FailableFunction
import java.util.concurrent.atomic.AtomicInteger

fun ClientGameTestContext.onClient(
    block: FailableConsumer<Minecraft, RuntimeException>
) = runOnClient(block)

fun <T> ClientGameTestContext.fromClient(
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

fun ValueGroup.option(path: String): Value<*> = path.split('/').fold<String, Value<*>>(this) { current, name ->
    val group = current as? ValueGroup ?: error("${current.name} has no option $name")
    group.containedValues.firstOrNull { it.name == name }
        ?: (group as? ModeValueGroup<*>)?.modes?.firstOrNull { it.name == name }
        ?: error("${group.name} has no option $name")
}

fun ValueGroup.set(path: String, value: String) = when (val option = option(path)) {
    is MultiChoiceListValue<*> -> option.deserializeFrom(Gson(), JsonArray().apply { value.split(',').forEach(::add) })
    else -> option.setByString(value)
}

fun <T> TestServerContext.query(block: FailableFunction<MinecraftServer, T, RuntimeException>) =
    computeOnServer(block)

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
