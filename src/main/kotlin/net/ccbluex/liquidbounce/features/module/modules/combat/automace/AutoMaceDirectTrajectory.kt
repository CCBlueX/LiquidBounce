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
package net.ccbluex.liquidbounce.features.module.modules.combat.automace

import java.util.function.UnaryOperator
import kotlin.jvm.optionals.getOrNull
import net.ccbluex.liquidbounce.features.module.modules.combat.automace.AutoMaceFlightPlan.PearlImpact
import net.ccbluex.liquidbounce.features.module.modules.combat.automace.AutoMaceFlightPlan.TargetStep
import net.minecraft.core.Direction.Axis
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3

internal fun velocityAfterSample(displacement: Vec3, ticks: Int, gravity: Double): Vec3 {
    val average: Vec3 = displacement.scale(1.0 / ticks)
    if (gravity == 0.0) return average

    val drag: Double = 0.98f.toDouble()
    val decay: Double = Math.pow(drag, (ticks).toDouble())
    val sum: Double = (1 - decay) / (1 - drag)
    val terminal: Double = gravity * drag / (1 - drag)
    return average.with(
        Axis.Y,
        (displacement.y + ticks * terminal) / sum * decay - terminal,
    )
}

internal fun directHit(
    initialTarget: TargetStep,
    inherited: Vec3,
    leadTicks: Int,
    eyeHeight: Double,
    reach: Double,
    advance: UnaryOperator<TargetStep>,
): AutoMaceFlightPlan? {
    var target = initialTarget
    val boxes = arrayListOf(target.box)
    var best: AutoMaceFlightPlan.Candidate? = null
    var firstIntercept = 50
    for (tick in 1..50) {
        if (tick > firstIntercept + 2) break
        while (boxes.size <= leadTicks + tick + 3) {
            target = advance.apply(target)
            boxes.add(target.box)
        }
        val candidate = directHitAtTick(boxes, inherited, leadTicks, tick, eyeHeight, reach) ?: continue
        firstIntercept = minOf(firstIntercept, tick)
        if (candidate.cost > (best?.cost ?: -1.0)) best = candidate
    }
    return best?.plan
}

private fun directHitAtTick(
    boxes: List<AABB>,
    inherited: Vec3,
    leadTicks: Int,
    tick: Int,
    eyeHeight: Double,
    reach: Double,
): AutoMaceFlightPlan.Candidate? {
    val start = position(inherited, tick - 1)
    val end = position(inherited, tick)
    val radius = 1.5 * travel(tick) + 0.3
    var best: AutoMaceFlightPlan.Candidate? = null
    val impact = AutoMaceDirectImpact(boxes, leadTicks, tick + 2, eyeHeight, reach)
    for (offset in -1..1) {
        val box = boxes[maxOf(0, leadTicks + tick + offset)]
        if (box.distanceToSqr(end) > radius * radius) continue
        for (height in -1..1) {
            val center = box.center.add(0.0, height * box.ysize * 0.2, 0.0)
            val aim = pearlDirection(center.subtract(start), center.subtract(end), tick)
            val candidate = impact.evaluate(aim, inherited) ?: continue
            if (best == null || candidate.cost > best.cost) best = candidate
        }
    }
    return best
}

private class AutoMaceDirectImpact(
    val boxes: List<AABB>,
    val leadTicks: Int,
    val lastStep: Int,
    val eyeHeight: Double,
    val reach: Double,
) {
    fun evaluate(aim: Vec3, inherited: Vec3): AutoMaceFlightPlan.Candidate? {
        val initial = aim.scale(1.5).add(inherited)
        val impact = directImpact(initial, boxes, leadTicks, lastStep, eyeHeight, reach) ?: return null
        var score = -impact.age * 0.05
        var worst = PEARL_SPREAD_SAMPLES.size
        for (jitter in -1..1) {
            val age = maxOf(0, leadTicks + jitter)
            val hits = PEARL_SPREAD_SAMPLES.count { spread ->
                directImpact(initial.add(spread), boxes, age, lastStep, eyeHeight, reach) != null
            }
            worst = minOf(worst, hits)
            score += if (jitter == 0) 2 * hits else hits
        }
        if (worst <= PEARL_SPREAD_SAMPLES.size / 2) return null
        return AutoMaceFlightPlan.Candidate(AutoMaceFlightPlan(aim, impact.age, impact.point), score + 4 * worst)
    }
}

internal fun pearlDirection(from: Vec3, to: Vec3, tick: Int): Vec3 {
    val startRadius: Double = 1.5 * travel(tick - 1)
    val endRadius: Double = 1.5 * travel(tick)
    var low = 0.0
    var high = 1.0
    for (i in 0..<8) {
        val fraction: Double = (low + high) * 0.5
        val radius: Double = startRadius + (endRadius - startRadius) * fraction
        if (from.lerp(to, fraction).lengthSqr() > radius * radius) {
            low = fraction
        } else {
            high = fraction
        }
    }
    return from.lerp(to, (low + high) * 0.5).normalize()
}

internal fun directImpact(
    velocity: Vec3,
    boxes: List<AABB>,
    leadTicks: Int,
    maxAge: Int,
    eyeHeight: Double,
    reach: Double,
): PearlImpact? {
    var start: Vec3 = position(velocity, 0)
    for (t in 1..maxAge) {
        val end: Vec3 = position(velocity, t)
        val box: AABB = boxes.get(t + leadTicks)

        val hit =
            box.inflate(((t - 2) / 20f).coerceIn(0f, 0.3f).toDouble()).clip(start, end).getOrNull()
        if (hit != null) {
            return if (box.distanceToSqr(start.add(0.0, eyeHeight, 0.0)) <= reach * reach) {
                PearlImpact(t, hit)
            } else {
                null
            }
        }
        start = end
    }
    return null
}
