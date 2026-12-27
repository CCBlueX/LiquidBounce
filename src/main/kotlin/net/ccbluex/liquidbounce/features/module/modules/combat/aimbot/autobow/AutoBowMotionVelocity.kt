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

import net.minecraft.util.Mth
import net.minecraft.world.entity.LivingEntity
import kotlin.math.abs
import kotlin.math.hypot

internal class AutoBowVelocityEstimate(
    val vx: Double,
    val vy: Double,
    val vz: Double,
    val effectiveAge: Double,
    val accelRatio: Double,
    val stale: Int,
)

internal object AutoBowMotionVelocity {

    fun collectPacketChanges(deque: ArrayDeque<AutoBowMotionSample>): List<AutoBowMotionSample> {
        val start = maxOf(0, deque.size - 120)
        val changes = ArrayList<AutoBowMotionSample>(64)
        var last = deque[start]
        changes.add(last)
        for (i in start + 1 until deque.size) {
            val sample = deque[i]
            if (sample.pos.distanceToSqr(last.pos) > 1.0E-10) {
                changes.add(sample)
                last = sample
            }
        }
        return changes
    }

    fun estimateVelocity(
        changes: List<AutoBowMotionSample>,
        cur: AutoBowMotionSample,
    ): AutoBowVelocityEstimate {
        val stale = cur.tick - changes.last().tick
        if (changes.size < 2 || stale >= 4) {
            return AutoBowVelocityEstimate(
                vx = 0.0,
                vy = 0.0,
                vz = 0.0,
                effectiveAge = 0.0,
                accelRatio = 1.0,
                stale = stale,
            )
        }
        val r1 = changes[changes.lastIndex]
        val r0 = changes[changes.lastIndex - 1]
        val dt1 = maxOf(1, r1.tick - r0.tick)
        if (dt1 > 6) {
            return AutoBowVelocityEstimate(
                vx = 0.0,
                vy = 0.0,
                vz = 0.0,
                effectiveAge = 0.0,
                accelRatio = 1.0,
                stale = stale,
            )
        }
        val vx1 = (r1.pos.x - r0.pos.x) / dt1
        val vz1 = (r1.pos.z - r0.pos.z) / dt1
        val vy = reconstructVerticalVelocity(changes, cur.onGround)
        val (vxPrev, vzPrev) = previousHorizontalVelocity(changes, vx1, vz1)
        val s1 = hypot(vx1, vz1)
        val sp = hypot(vxPrev, vzPrev)
        val accelRatio = if (sp > 0.04) s1 / sp else 1.0
        val aligned = s1 > 0.03 && sp > 0.03 && (vx1 * vxPrev + vz1 * vzPrev) / (s1 * sp) > 0.90
        var vx = if (aligned) 0.72 * vx1 + 0.28 * vxPrev else vx1
        var vz = if (aligned) 0.72 * vz1 + 0.28 * vzPrev else vz1
        val age = when (stale) {
            0 -> 0.0
            1 -> 1.0
            2 -> {
                vx *= 0.55
                vz *= 0.55
                1.0
            }
            else -> {
                vx *= 0.18
                vz *= 0.18
                0.5
            }
        }
        return AutoBowVelocityEstimate(
            vx = vx,
            vy = vy,
            vz = vz,
            effectiveAge = age,
            accelRatio = accelRatio,
            stale = stale,
        )
    }

    fun estimateYawMotion(deque: ArrayDeque<AutoBowMotionSample>): Pair<Double, Double> {
        val last = deque.last()
        val i4 = maxOf(0, deque.size - 5)
        val i2 = maxOf(0, deque.size - 3)
        val d4 = Mth.wrapDegrees(last.yRot - deque[i4].yRot).toDouble()
        val d2 = Mth.wrapDegrees(last.yRot - deque[i2].yRot).toDouble()
        val dt4 = maxOf(1, last.tick - deque[i4].tick)
        val dt2 = maxOf(1, last.tick - deque[i2].tick)
        return (0.5 * (d4 / dt4) + 0.5 * (d2 / dt2)) to abs(d4)
    }

    fun estimateAverageVelocity(
        deque: ArrayDeque<AutoBowMotionSample>,
        fallbackX: Double,
        fallbackZ: Double,
    ): Pair<Double, Double> {
        if (deque.size < 11) {
            return fallbackX to fallbackZ
        }
        val first = deque[deque.size - 11]
        val last = deque.last()
        val dt = maxOf(1, last.tick - first.tick)
        return (last.pos.x - first.pos.x) / dt to (last.pos.z - first.pos.z) / dt
    }

    fun estimateRecentHorizontalVelocity(deque: ArrayDeque<AutoBowMotionSample>): Pair<Double, Double> {
        if (deque.size < 2) {
            return 0.0 to 0.0
        }
        val last = deque.last()
        val prevIdx = maxOf(0, deque.size - 4)
        val prev = deque[prevIdx]
        val dt = last.tick - prev.tick
        if (dt !in 1..6) {
            return 0.0 to 0.0
        }
        val vx = (last.pos.x - prev.pos.x) / dt
        val vz = (last.pos.z - prev.pos.z) / dt
        return if (hypot(vx, vz) < 0.7) vx to vz else 0.0 to 0.0
    }

    private fun previousHorizontalVelocity(
        changes: List<AutoBowMotionSample>,
        fallbackX: Double,
        fallbackZ: Double,
    ): Pair<Double, Double> {
        if (changes.size < 3) {
            return fallbackX to fallbackZ
        }
        val r0 = changes[changes.lastIndex - 1]
        val rm = changes[changes.lastIndex - 2]
        val dtm = maxOf(1, r0.tick - rm.tick)
        if (dtm > 4) {
            return fallbackX to fallbackZ
        }
        return (r0.pos.x - rm.pos.x) / dtm to (r0.pos.z - rm.pos.z) / dtm
    }

    private fun reconstructVerticalVelocity(
        changes: List<AutoBowMotionSample>,
        onGround: Boolean,
    ): Double {
        val r1 = changes[changes.lastIndex]
        val r0 = changes[changes.lastIndex - 1]
        val dt1 = maxOf(1, r1.tick - r0.tick)
        val dy = r1.pos.y - r0.pos.y
        if (onGround && abs(dy) < 0.04) {
            return 0.0
        }
        val dyPrev = if (changes.size >= 3) r0.pos.y - changes[changes.lastIndex - 2].pos.y else 0.0
        val jump = LivingEntity.BASE_JUMP_POWER.toDouble()
        val gravity = LivingEntity.DEFAULT_BASE_GRAVITY
        val afterOne = (jump - gravity) * AIR_VERTICAL_DRAG
        val afterTwo = (afterOne - gravity) * AIR_VERTICAL_DRAG

        if (dyPrev <= 0.04 && dy > 0.22) {
            return when (dt1) {
                1 -> (dy - gravity) * AIR_VERTICAL_DRAG
                2 -> if (abs(dy - jump) < abs(dy - (jump + afterOne))) afterOne else afterTwo
                3 -> when {
                    dy < 0.58 -> afterOne
                    dy < 0.88 -> afterTwo
                    else -> (afterTwo - gravity) * AIR_VERTICAL_DRAG
                }
                else -> dy / dt1
            }
        }
        return invertFreeFall(dy, dt1, gravity)
    }

    private fun invertFreeFall(dy: Double, dt: Int, gravity: Double): Double = when (dt) {
        1 -> (dy - gravity) * AIR_VERTICAL_DRAG
        2 -> {
            val va = (dy + gravity * AIR_VERTICAL_DRAG) / (1.0 + AIR_VERTICAL_DRAG)
            val vb = (va - gravity) * AIR_VERTICAL_DRAG
            (vb - gravity) * AIR_VERTICAL_DRAG
        }
        3 -> {
            val d2 = AIR_VERTICAL_DRAG * AIR_VERTICAL_DRAG
            val va = (dy + gravity * (AIR_VERTICAL_DRAG + AIR_VERTICAL_DRAG + d2)) / (1.0 + AIR_VERTICAL_DRAG + d2)
            val v1 = (va - gravity) * AIR_VERTICAL_DRAG
            val v2 = (v1 - gravity) * AIR_VERTICAL_DRAG
            (v2 - gravity) * AIR_VERTICAL_DRAG
        }
        else -> dy / dt
    }
}
