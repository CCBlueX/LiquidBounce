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
package net.ccbluex.liquidbounce.features.module.modules.combat.aimbot.autobow

import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap
import net.ccbluex.agent.simulation.PositionExtrapolation
import net.ccbluex.liquidbounce.event.EventListener
import net.ccbluex.liquidbounce.event.events.DisconnectEvent
import net.ccbluex.liquidbounce.event.events.GameTickEvent
import net.ccbluex.liquidbounce.event.events.WorldChangeEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.utils.client.mc
import net.ccbluex.liquidbounce.utils.entity.PlayerSimulationCache
import net.ccbluex.liquidbounce.utils.entity.serverPosition
import net.ccbluex.liquidbounce.utils.kotlin.EventPriorityConvention
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.phys.Vec3

private const val MAX_SERVER_POS_DELTA_SQ = 25.0
private const val MOVE_EPSILON_SQ = 1e-8
private const val MAX_VELOCITY_SPAN_TICKS = 6
private const val STATIONARY_TIMEOUT_TICKS = 4
private const val MAX_TRACKED_AGE_TICKS = 3
// 1 tick server->client delivery of serverPosition + 1 tick client->server serverRotation release latency
private const val SERVER_ROTATION_RELEASE_LAG_TICKS = 2.0

/**
 * Tracks each living entity's uninterpolated [LivingEntity.serverPosition] updates across client ticks.
 *
 * Eliminates two systematic sources of lateral error on orthogonally moving targets:
 * 1. Client entity interpolation lag (`entity.position()` trails `serverPosition` by 2–5 ticks).
 * 2. Packet interval jitter (`ServerEntity` only sends movement packets every 2–3 ticks) and
 *    lerp-damped client velocity (`entity.position() - xo`).
 */
internal object AutoBowServerPositionTracker : EventListener {

    private data class TrackedState(
        var lastServerPos: Vec3,
        var lastUpdateTick: Int,
        var lastSeenTick: Int,
        var velocityPerTick: Vec3,
    )

    private val states = Int2ObjectOpenHashMap<TrackedState>()
    private var currentTick: Int = 0

    override val running: Boolean
        get() = true

    @Suppress("unused")
    private val tickHandler = handler<GameTickEvent>(priority = EventPriorityConvention.FIRST_PRIORITY) {
        currentTick++
        val level = mc.level ?: run {
            states.clear()
            return@handler
        }

        for (entity in level.entitiesForRendering()) {
            if (entity is LivingEntity && entity !== mc.player) {
                observe(entity)
            }
        }

        // Prune entities that are no longer present in the world
        val iterator = states.int2ObjectEntrySet().fastIterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (currentTick - entry.value.lastSeenTick > STATIONARY_TIMEOUT_TICKS) {
                iterator.remove()
            }
        }
    }

    @Suppress("unused")
    private val worldChangeHandler = handler<WorldChangeEvent> {
        states.clear()
    }

    @Suppress("unused")
    private val disconnectHandler = handler<DisconnectEvent> {
        states.clear()
    }

    fun uninterpolatedPosition(entity: LivingEntity): Vec3 {
        val serverPos = entity.serverPosition
        val clientPos = entity.position()
        return if (serverPos.distanceToSqr(clientPos) < MAX_SERVER_POS_DELTA_SQ) serverPos else clientPos
    }

    /**
     * Exact lead in ticks needed to compensate for `RotationManager.serverRotation` release latency
     * (`1.0` tick) plus the age of the last received server position packet (`0..3` ticks).
     */
    fun releaseLeadTicks(entity: LivingEntity): Double {
        val state = observe(entity)
        val packetAge = if (state.velocityPerTick.lengthSqr() > MOVE_EPSILON_SQ) {
            (currentTick - state.lastUpdateTick).coerceIn(0, MAX_TRACKED_AGE_TICKS).toDouble()
        } else {
            0.0
        }
        return SERVER_ROTATION_RELEASE_LAG_TICKS + packetAge
    }

    /**
     * Builds a server-position-anchored [PositionExtrapolation] with exact release lead.
     * For [Player]s, preserves [PlayerSimulationCache]'s full physics simulation; for other
     * [LivingEntity] targets, uses the undamped server-packet velocity instead of lerp-damped `pos - xo`.
     */
    fun extrapolateForBowRelease(entity: LivingEntity): PositionExtrapolation {
        val state = observe(entity)
        val serverPos = state.lastServerPos
        val lead = releaseLeadTicks(entity)

        if (entity is Player) {
            val baseExtrap = PlayerSimulationCache.extrapolate(entity)
            val interpOffset = serverPos.subtract(entity.position())
            return PositionExtrapolation { ticks ->
                baseExtrap.getPositionInTicks(ticks + lead).add(interpOffset)
            }
        }

        val vel = state.velocityPerTick
        return PositionExtrapolation { ticks ->
            val shifted = ticks + lead
            serverPos.add(vel.x * shifted, vel.y * shifted, vel.z * shifted)
        }
    }

    private fun observe(entity: LivingEntity): TrackedState {
        val serverPos = uninterpolatedPosition(entity)
        val existing = states.get(entity.id)
        if (existing == null) {
            val created = TrackedState(
                lastServerPos = serverPos,
                lastUpdateTick = currentTick,
                lastSeenTick = currentTick,
                velocityPerTick = Vec3.ZERO,
            )
            states.put(entity.id, created)
            return created
        }

        existing.lastSeenTick = currentTick
        val deltaSq = serverPos.distanceToSqr(existing.lastServerPos)
        if (deltaSq > MOVE_EPSILON_SQ) {
            val deltaTicks = (currentTick - existing.lastUpdateTick).coerceAtLeast(1)
            existing.velocityPerTick = if (deltaTicks <= MAX_VELOCITY_SPAN_TICKS) {
                serverPos.subtract(existing.lastServerPos).scale(1.0 / deltaTicks)
            } else {
                Vec3.ZERO
            }
            existing.lastServerPos = serverPos
            existing.lastUpdateTick = currentTick
        } else if (currentTick - existing.lastUpdateTick > STATIONARY_TIMEOUT_TICKS) {
            existing.velocityPerTick = Vec3.ZERO
        }

        return existing
    }
}
