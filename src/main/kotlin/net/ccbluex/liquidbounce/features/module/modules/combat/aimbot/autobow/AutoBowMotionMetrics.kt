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

import net.ccbluex.liquidbounce.utils.inventory.EquipmentSlotChoice
import net.minecraft.world.entity.LivingEntity
import kotlin.math.abs
import kotlin.math.hypot

internal object AutoBowMotionMetrics {

    fun estimateWindowCenter(deque: ArrayDeque<AutoBowMotionSample>, window: Int): Pair<Double, Double> {
        val count = minOf(deque.size, window)
        val start = deque.size - count
        var sx = 0.0
        var sz = 0.0
        for (i in start until deque.size) {
            sx += deque[i].pos.x
            sz += deque[i].pos.z
        }
        return sx / count to sz / count
    }

    fun estimateConfinementRadius(deque: ArrayDeque<AutoBowMotionSample>): Double {
        if (deque.size < 25) {
            return 99.0
        }
        val count = minOf(deque.size, 40)
        val start = deque.size - count
        val (mx, mz) = estimateWindowCenter(deque, count)
        var maxDist = 0.0
        for (i in start until deque.size) {
            val p = deque[i].pos
            val d = hypot(p.x - mx, p.z - mz)
            if (d > maxDist) {
                maxDist = d
            }
        }
        return maxDist
    }

    fun estimateAirFraction(deque: ArrayDeque<AutoBowMotionSample>): Double {
        val count = minOf(deque.size, 40)
        if (count == 0) {
            return 0.0
        }
        val start = deque.size - count
        var airCount = 0
        for (i in start until deque.size) {
            if (!deque[i].onGround) {
                airCount++
            }
        }
        return airCount.toDouble() / count
    }

    fun estimateClimbRate(deque: ArrayDeque<AutoBowMotionSample>): Double {
        if (deque.size < 12) {
            return 0.0
        }
        val first = deque[deque.size - 12]
        val last = deque.last()
        val dt = maxOf(1, last.tick - first.tick)
        return (last.pos.y - first.pos.y) / dt
    }

    fun estimateStraightness(deque: ArrayDeque<AutoBowMotionSample>): Double {
        if (deque.size < 11) {
            return 1.0
        }
        val start = deque.size - 11
        var pathLen = 0.0
        for (i in start + 1 until deque.size) {
            val a = deque[i - 1].pos
            val b = deque[i].pos
            pathLen += hypot(b.x - a.x, b.z - a.z)
        }
        if (pathLen <= 0.3) {
            return 1.0
        }
        val first = deque[start].pos
        val last = deque.last().pos
        return (hypot(last.x - first.x, last.z - first.z) / pathLen).coerceIn(0.0, 1.0)
    }

    fun estimateActivePersistence(deque: ArrayDeque<AutoBowMotionSample>): Pair<Double, Double> {
        if (deque.size < 20) {
            return 0.0 to 0.0
        }
        val start = maxOf(0, deque.size - 100)
        val stride = 2
        val count = (deque.size - 1 - start) / stride + 1
        if (count < 9) {
            return 0.0 to 0.0
        }
        var num = 0.0
        var den = 0.0
        val horizonSteps = 6
        for (i in 1 until count - horizonSteps) {
            val prevPos = deque[start + (i - 1) * stride].pos
            val curPos = deque[start + i * stride].pos
            val futPos = deque[start + (i + horizonSteps) * stride].pos
            val vx = (curPos.x - prevPos.x) * 0.5
            val vz = (curPos.z - prevPos.z) * 0.5
            val spd = hypot(vx, vz)
            val dx = futPos.x - curPos.x
            val dz = futPos.z - curPos.z
            if (spd !in 0.10..0.65 || hypot(dx, dz) > 10.0) {
                continue
            }
            val gx = vx * 12.0
            val gz = vz * 12.0
            num += dx * gx + dz * gz
            den += gx * gx + gz * gz
        }
        return num to den
    }

    fun playerTeamColor(entity: LivingEntity): Int =
        EquipmentSlotChoice.HEAD.getArmorColor(entity)
            ?: EquipmentSlotChoice.CHEST.getArmorColor(entity)
            ?: EquipmentSlotChoice.LEGS.getArmorColor(entity)
            ?: EquipmentSlotChoice.FEET.getArmorColor(entity)
            ?: -1

    fun countStillTicks(deque: ArrayDeque<AutoBowMotionSample>): Int {
        val last = deque.last()
        var still = 0
        for (i in deque.size - 2 downTo maxOf(0, deque.size - 45)) {
            val sample = deque[i]
            val horiz = hypot(sample.pos.x - last.pos.x, sample.pos.z - last.pos.z)
            if (horiz > 0.03 || abs(sample.pos.y - last.pos.y) > 0.05) {
                break
            }
            still = last.tick - sample.tick
        }
        return still
    }

    fun countRecentJumps(deque: ArrayDeque<AutoBowMotionSample>): Int {
        if (deque.size < 16) {
            return 0
        }
        val start = maxOf(2, deque.size - 36)
        var jumps = 0
        for (i in start until deque.size) {
            val dy = deque[i].pos.y - deque[i - 1].pos.y
            val dyPrev = deque[i - 1].pos.y - deque[i - 2].pos.y
            if (dy > 0.22 && dyPrev <= 0.06) {
                jumps++
            }
        }
        return jumps
    }

    fun countRecentReversals(changes: List<AutoBowMotionSample>): Int {
        if (changes.size < 5) {
            return 0
        }
        val start = maxOf(1, changes.size - 10)
        var prevDx = 0.0
        var prevDz = 0.0
        var reversals = 0
        for (i in start until changes.size) {
            val dx = changes[i].pos.x - changes[i - 1].pos.x
            val dz = changes[i].pos.z - changes[i - 1].pos.z
            if (hypot(dx, dz) > 0.06) {
                if (hypot(prevDx, prevDz) > 0.06 && dx * prevDx + dz * prevDz < 0.0) {
                    reversals++
                }
                prevDx = dx
                prevDz = dz
            }
        }
        return reversals
    }
}
