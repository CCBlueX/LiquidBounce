/*
 * This file is part of LiquidBounce (https://github.com/CCBlueX/LiquidBounce)
 *
 * Copyright (c) 2015 - 2026 CCBlueX
 *
 * LiquidBounce is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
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
    val boxes = ArrayList<AABB>()
    boxes.add(target.box)
    var best: AutoMaceFlightPlan? = null
    var bestScore: Double = -1.0
    var firstIntercept: Int = 50
    for (t in 1..50) {
        if (t > firstIntercept + 2) break
        while (boxes.size <= leadTicks + t + 3) {
            target = advance.apply(target)
            boxes.add(target.box)
        }
        val baseStart: Vec3 = position(inherited, t - 1)
        val baseEnd: Vec3 = position(inherited, t)
        for (offset in -1..1) {
            val box: AABB = boxes.get(Math.max(0, leadTicks + t + offset))
            if (box.distanceToSqr(baseEnd) > Math.pow(1.5 * travel(t) + 0.3, 2.0)) continue
            for (height in -1..1) {
                val center: Vec3 = box.getCenter().add(0.0, height * box.getYsize() * 0.2, 0.0)
                val aim: Vec3 =
                    pearlDirection(center.subtract(baseStart), center.subtract(baseEnd), t)
                val initial: Vec3 = aim.scale(1.5).add(inherited)
                val lastStep: Int = t + 2
                val impact = directImpact(initial, boxes, leadTicks, lastStep, eyeHeight, reach)
                if (impact == null) continue

                var score: Double = -impact.age * 0.05
                var worst: Int = PEARL_SPREAD_SAMPLES.size
                for (jitter in -1..1) {
                    val age: Int = Math.max(0, leadTicks + jitter)
                    var hits: Int = 0
                    for (spread in PEARL_SPREAD_SAMPLES) {
                        if (
                            directImpact(
                                initial.add(spread),
                                boxes,
                                age,
                                lastStep,
                                eyeHeight,
                                reach,
                            ) != null
                        ) {
                            hits++
                        }
                    }
                    worst = Math.min(worst, hits)
                    score += if (jitter == 0) 2 * hits else hits
                }
                if (worst <= PEARL_SPREAD_SAMPLES.size / 2) continue
                firstIntercept = Math.min(firstIntercept, t)
                score += 4 * worst
                if (score > bestScore) {
                    bestScore = score
                    best = AutoMaceFlightPlan(aim, impact.age, impact.point)
                }
            }
        }
    }
    return best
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
