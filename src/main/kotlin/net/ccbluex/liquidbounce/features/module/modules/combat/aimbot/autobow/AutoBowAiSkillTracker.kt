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
import net.ccbluex.liquidbounce.utils.math.minus
import net.ccbluex.liquidbounce.utils.math.plus
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.phys.Vec3
import java.util.UUID
import kotlin.math.exp

internal class AutoBowAiSkillTracker {

    private class SkillSnapshot(
        val tick: Int,
        val ai4: Vec3,
        val ai8: Vec3,
        val code4: Vec3,
        val code8: Vec3,
    )

    private val history = hashMapOf<UUID, ArrayDeque<SkillSnapshot>>()
    private val posteriors = hashMapOf<UUID, Double>()

    fun codeSkill(targetId: UUID): Double = posteriors[targetId] ?: 0.5

    fun recordSnapshot(
        target: LivingEntity,
        tick: Int,
        predicted: AutoBowAiPrediction.TargetMotion,
        codeSnap: AutoBowCodeSnapshot,
    ) {
        val deque = history.getOrPut(target.uuid) { ArrayDeque(12) }
        if (deque.lastOrNull()?.tick == tick) {
            return
        }
        val age = (tick - predicted.tick).toDouble()
        val motion = predicted.motion
        val origin = target.serverPosition - motion.offsetAt(age)
        val ai4 = origin + motion.offsetAt(age + 4.0)
        val ai8 = origin + motion.offsetAt(age + 8.0)
        val code4 = codeSnap.path.positionAt(4.0)
        val code8 = codeSnap.path.positionAt(8.0)
        deque.addLast(SkillSnapshot(tick = tick, ai4 = ai4, ai8 = ai8, code4 = code4, code8 = code8))
        while (deque.size > 10) {
            deque.removeFirst()
        }
    }

    fun update(level: ClientLevel, tick: Int) {
        val active = hashSetOf<UUID>()
        val motionHistory = AutoBowPrediction.motionHistory
        for (entity in level.players()) {
            val id = entity.uuid
            active.add(id)
            val deque = history[id] ?: continue
            if (!motionHistory.isFreshPacket(id, tick)) {
                continue
            }
            val obs = entity.serverPosition
            var pCode = posteriors[id] ?: 0.5
            for (snap in deque) {
                val dt = tick - snap.tick
                if (dt == 4) {
                    pCode = updatePosterior(pCode, snap.code4, snap.ai4, obs, sigma = 0.42)
                } else if (dt == 8) {
                    pCode = updatePosterior(pCode, snap.code8, snap.ai8, obs, sigma = 0.78)
                }
            }
            posteriors[id] = pCode
        }
        history.keys.retainAll(active)
        posteriors.keys.retainAll(active)
    }

    fun reset() {
        history.clear()
        posteriors.clear()
    }

    private fun updatePosterior(
        current: Double,
        codePred: Vec3,
        aiPred: Vec3,
        obs: Vec3,
        sigma: Double,
    ): Double {
        val invTwoVar = 0.5 / (sigma * sigma)
        val cdx = codePred.x - obs.x
        val cdz = codePred.z - obs.z
        val adx = aiPred.x - obs.x
        val adz = aiPred.z - obs.z
        val llCode = -(cdx * cdx + cdz * cdz) * invTwoVar
        val llAi = -(adx * adx + adz * adz) * invTwoVar
        val maxLl = maxOf(llCode, llAi)
        val likCode = 0.28 + 0.72 * exp(llCode - maxLl)
        val likAi = 0.28 + 0.72 * exp(llAi - maxLl)
        val priorCode = 0.86 * current + 0.14 * 0.5
        val num = priorCode * likCode
        val den = num + (1.0 - priorCode) * likAi
        return if (den > 1e-9) (num / den).coerceIn(0.18, 0.82) else 0.5
    }
}
