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

import net.ccbluex.liquidbounce.utils.entity.serverPosition
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.world.phys.Vec3
import java.util.UUID
import kotlin.math.exp

internal class AutoBowImmTracker {

    private class Snapshot(
        val tick: Int,
        val pred4: Array<Vec3>,
        val pred8: Array<Vec3>,
    )

    private val posteriors = hashMapOf<UUID, DoubleArray>()
    private val history = hashMapOf<UUID, ArrayDeque<Snapshot>>()

    fun posterior(targetId: UUID): DoubleArray? = posteriors[targetId]

    fun recordSnapshot(targetId: UUID, tick: Int, path: AutoBowPredictedPath) {
        val pred4 = path.baseModePositionsAt(4) ?: return
        val pred8 = path.baseModePositionsAt(8) ?: return
        val deque = history.getOrPut(targetId) { ArrayDeque(12) }
        if (deque.lastOrNull()?.tick == tick) {
            return
        }
        deque.addLast(Snapshot(tick, pred4, pred8))
        while (deque.size > 10) {
            deque.removeFirst()
        }
    }

    fun update(level: ClientLevel, motionHistory: AutoBowMotionHistory, tick: Int) {
        val active = hashSetOf<UUID>()
        for (entity in level.players()) {
            val id = entity.uuid
            active.add(id)
            val deque = history[id] ?: continue
            if (!motionHistory.isFreshPacket(id, tick)) {
                continue
            }
            val obs = entity.serverPosition
            var post = posteriors[id]
            for (snap in deque) {
                val dt = tick - snap.tick
                if (dt == 4) {
                    post = bayesianUpdate(post, snap.pred4, obs, sigma = 0.38, stay = 0.85, likFloor = 0.25)
                } else if (dt == 8) {
                    post = bayesianUpdate(post, snap.pred8, obs, sigma = 0.72, stay = 0.88, likFloor = 0.25)
                }
            }
            if (post != null) {
                posteriors[id] = post
            }
        }
        posteriors.keys.retainAll(active)
        history.keys.retainAll(active)
    }

    fun clear() {
        posteriors.clear()
        history.clear()
    }

    private fun bayesianUpdate(
        current: DoubleArray?,
        preds: Array<Vec3>,
        obs: Vec3,
        sigma: Double,
        stay: Double,
        likFloor: Double,
    ): DoubleArray {
        val post = current ?: doubleArrayOf(0.46, 0.24, 0.30)
        val invTwoVar = 0.5 / (sigma * sigma)
        val ll = DoubleArray(3)
        var maxLl = Double.NEGATIVE_INFINITY
        for (m in 0 until 3) {
            val dx = preds[m].x - obs.x
            val dz = preds[m].z - obs.z
            ll[m] = -(dx * dx + dz * dz) * invTwoVar
            if (ll[m] > maxLl) {
                maxLl = ll[m]
            }
        }
        val base = doubleArrayOf(0.46, 0.24, 0.30)
        val next = DoubleArray(3)
        var sum = 0.0
        for (m in 0 until 3) {
            val prior = stay * post[m] + (1.0 - stay) * base[m]
            val lik = exp(ll[m] - maxLl)
            next[m] = prior * (likFloor + (1.0 - likFloor) * lik)
            sum += next[m]
        }
        if (sum > 1.0E-9) {
            for (m in 0 until 3) {
                next[m] /= sum
            }
        }
        return next
    }
}
