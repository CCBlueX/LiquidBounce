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
import net.ccbluex.liquidbounce.config.ConfigSystem
import net.ccbluex.liquidbounce.config.types.group.ValueGroup
import net.ccbluex.liquidbounce.event.EventListener
import net.ccbluex.liquidbounce.event.events.PacketEvent
import net.ccbluex.liquidbounce.event.events.TransferOrigin
import net.ccbluex.liquidbounce.features.command.CommandManager
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.protocol.Packet
import net.minecraft.world.item.Item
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

/** Runs [block], then turns [groups] off and puts their settings back. */
fun ClientGameTestContext.restoring(vararg groups: ValueGroup, block: Runnable) {
    val saved = fromClient { groups.map { ConfigSystem.serializeValueGroup(it) } }
    try {
        block.run()
    } finally {
        onClient {
            for ((group, config) in groups.zip(saved)) {
                if (group is ClientModule) {
                    group.enabled = false
                }
                ConfigSystem.deserializeValueGroup(group, config)
            }
        }
    }
}

fun ClientGameTestContext.playerPosition(): Vec3 = fromClient { checkNotNull(it.player).position() }

fun GameTestScope.stock(item: Item, count: Int = 64, components: String = "") {
    run("clear $playerName")
    val id = BuiltInRegistries.ITEM.getKey(item)
    run("give $playerName $id$components $count")
    awaitClient("$count of ${id.path}") { it.player?.inventory?.countItem(item) == count }
}

fun GameTestScope.slotCenter(menuSlot: Int): Pair<Double, Double> = client { mc ->
    val screen = mc.gui.screen() as AbstractContainerScreen<*>
    val slot = screen.menu.slots[menuSlot]
    val window = mc.window
    val x = (screen.leftPos + slot.x + 8.0) * window.screenWidth / window.guiScaledWidth
    val y = (screen.topPos + slot.y + 8.0) * window.screenHeight / window.guiScaledHeight
    x to y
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

fun GameTestScope.awaitCondition(description: String, maxTicks: Int = 200, condition: () -> Boolean) {
    repeat(maxTicks) {
        if (condition()) {
            return
        }
        ticks(1)
    }
    throw AssertionError("Timed out waiting for $description")
}
