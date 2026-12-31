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
package net.ccbluex.liquidbounce.features.module.modules.combat.tpaura

import net.ccbluex.liquidbounce.utils.client.isOlderThan1_19_4
import net.ccbluex.liquidbounce.utils.client.mc
import net.minecraft.network.protocol.game.ClientboundDamageEventPacket
import net.minecraft.network.protocol.game.ClientboundEntityEventPacket
import net.minecraft.world.entity.LivingEntity
import java.util.concurrent.ConcurrentLinkedQueue

internal class TpAuraHits(private val soundHints: TpAuraSoundHints) {

    val hurts = ConcurrentLinkedQueue<Int>()
    @Volatile
    var watchId = 0

    var awaitingHit: LivingEntity? = null
        private set
    var waitUntil = 0
    var hits = 0
        private set
    var misses = 0
        private set
    var history: List<Boolean> = emptyList()
        private set
    private val hitHistory = ArrayDeque<Boolean>()

    fun clear() {
        hits = 0
        misses = 0
        hitHistory.clear()
        history = emptyList()
        clearPending()
    }

    fun clearPending() {
        hurts.clear()
        awaitingHit = null
        waitUntil = 0
        watchId = 0
    }

    fun setAwaiting(target: LivingEntity?, fallbackId: Int) {
        awaitingHit = target
        watchId = target?.id ?: fallbackId
    }

    fun drain(tick: Int, fallbackId: Int) {
        while (true) {
            val hurtId = hurts.poll() ?: return
            val waiting = awaitingHit
            if (waiting == null || hurtId != waiting.id) continue

            setAwaiting(null, fallbackId)
            record(true)
            soundHints.play(soundHints.hitSuccess, tick)
        }
    }

    fun settle(tick: Int, fallbackId: Int) {
        awaitingHit ?: return
        setAwaiting(null, fallbackId)
        record(false)
        soundHints.play(soundHints.hitFail, tick)
    }

    private fun record(hit: Boolean) {
        if (hit) hits++ else misses++
        hitHistory.addLast(hit)
        while (hitHistory.size > 12) {
            hitHistory.removeFirst()
        }
        history = hitHistory.toList()
    }

    companion object {
        fun isHitFromUs(packet: ClientboundDamageEventPacket): Boolean {
            val selfId = mc.player?.id ?: return false
            return packet.sourceCauseId() == selfId || packet.sourceDirectId() == selfId
        }

        fun isLegacyHurt(packet: ClientboundEntityEventPacket): Boolean =
            packet.eventId.toInt() == 2 && isOlderThan1_19_4
    }
}
