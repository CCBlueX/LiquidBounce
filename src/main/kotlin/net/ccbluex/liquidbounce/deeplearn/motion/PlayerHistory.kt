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

package net.ccbluex.liquidbounce.deeplearn.motion

import net.ccbluex.liquidbounce.event.EventListener
import net.ccbluex.liquidbounce.event.events.WorldChangeEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.utils.entity.serverPosition
import net.ccbluex.liquidbounce.utils.math.times
import net.minecraft.SharedConstants
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.core.BlockPos
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.game.ClientboundSwingAnimationPacket
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.block.state.BlockState
import java.util.UUID
import java.util.concurrent.ConcurrentLinkedQueue

internal class PlayerHistory : EventListener {

    private val history = ArrayDeque<SceneTick>()
    private val swings = ConcurrentLinkedQueue<Int>()
    private var actions = PlayerActions()
    private var players = emptyMap<Player, TrackedPlayer>()
    private var entities = emptyMap<Entity, EntityTick>()

    val ticks: List<SceneTick> get() = history.toList()

    @Suppress("unused")
    private val worldChangeHandler = handler<WorldChangeEvent> {
        clear()
    }

    fun record(level: ClientLevel) {
        players = level.players().associateWith { player ->
            players[player]?.takeIf { it.player === player } ?: TrackedPlayer(player)
        }
        entities = level.entitiesForRendering().filter { EntityClass.of(it) > EntityClass.PLAYER }
            .associateWith { it.toTick(entities[it]) }

        val swung = generateSequence { swings.poll() }.mapNotNullTo(hashSetOf()) { level.getEntity(it)?.uuid }
        players.values.filter { it.hasNewSwing() }.mapTo(swung) { it.player.uuid }

        val living = players.values.onEach { it.update(level) }.filter { it.isPlaying() }.map { it.toTick() }
        add(SceneTick(actions.tick(living, swung), entities.values.filter { it.isNearAny(living) }))
    }

    fun handle(packet: Packet<*>) {
        if (packet is ClientboundSwingAnimationPacket) {
            swings += packet.entityId
        }
    }

    fun handleBlockChange(pos: BlockPos, oldState: BlockState, newState: BlockState) =
        actions.changeBlock(pos, oldState, newState)

    fun surroundings(level: ClientLevel, target: UUID): PlayerSurroundings {
        val living = history.last().players
        return SurroundingsSampler(level, living.first { it.id == target })
            .sample(living, entities.values.filter { it.type.isItem })
    }

    fun contiguousTicks(id: UUID): Int {
        var later: PlayerTick? = null
        var count = 0
        for (tick in history.asReversed()) {
            val earlier = tick.players.firstOrNull { it.id == id } ?: break
            if (later != null && later.pos.distanceTo(earlier.pos) > 2.5) {
                break
            }
            later = earlier
            count++
        }
        return count
    }

    fun packetAge(id: UUID): Int {
        val positions = history.takeLast(5).map { tick -> tick.players.firstOrNull { it.id == id }?.pos }
        return positions.asReversed().zipWithNext().indexOfFirst { (later, earlier) -> later != earlier }
            .coerceAtLeast(0)
    }

    fun isHovering(id: UUID): Boolean {
        val recent = history.takeLast(15).mapNotNull { tick -> tick.players.firstOrNull { it.id == id } }
        return recent.size == 15 && recent.none { PlayerFlag.ON_GROUND in it } &&
            recent.maxOf { it.pos.y } - recent.minOf { it.pos.y } < 0.5
    }

    fun add(tick: SceneTick) {
        history += tick
        if (history.size > PLAYER_TICKS) {
            history.removeFirst()
        }
    }

    fun clear() {
        history.clear()
        swings.clear()
        actions = PlayerActions()
        players = emptyMap()
        entities = emptyMap()
    }
}

private fun Entity.toTick(previous: EntityTick?): EntityTick {
    val type = EntityClass.of(this)
    return previous?.takeIf { it.pos == serverPosition && it.type == type } ?: EntityTick(
        id = id,
        type = type,
        pos = serverPosition,
        velocity = deltaMovement * SharedConstants.TICKS_PER_SECOND.toDouble(),
        yRot = yRot,
        xRot = xRot,
    )
}

private fun EntityTick.isNearAny(players: List<PlayerTick>) =
    players.any { it.pos.closerThan(pos, if (type.isItem) 24.0 else 64.0) }
