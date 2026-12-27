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

import net.ccbluex.liquidbounce.features.module.modules.combat.automace.AutoMaceFlightPlan.Intercept
import net.minecraft.core.Direction.Axis
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3

internal fun verticalEntry(v: Vec3, age: Int, fire: Int, origin: Vec3, motion: Vec3): Intercept? {
    val n: Int = age - fire - 1
    if (n <= 0) return null
    val start: Vec3 = position(v, age - 1)
    val end: Vec3 = position(v, age)
    val diff: Vec3 = end.subtract(start)
    val base: Vec3 = origin.add(motion.scale(n.toDouble())).add(0.0, CENTER_Y, 0.0)
    val mid: Vec3 = start.lerp(end, 0.5).subtract(base)
    val lateral: Vec3 = mid.with(Axis.Y, 0.0)
    val horizontal: Double = lateral.horizontalDistance()
    val radius: Double = 1.5 * n
    var best: Intercept? = null
    for (i in -4..4) {
        val r: Double = horizontal + i * 0.04
        if (r < 0 || r >= radius) continue
        val y: Double = Math.sqrt(radius * radius - r * r)
        if (Math.abs(y - mid.y - Math.copySign(HALF, diff.y)) > Math.abs(diff.y) * 0.5) {
            continue
        }
        val wind: Vec3 = lateral.normalize().scale(r).add(0.0, y, 0.0)
        val center: Vec3 = base.add(wind)
        if (AABB.ofSize(center, 2 * HALF, 2 * HALF, 2 * HALF).clip(start, end).isEmpty()) {
            continue
        }
        val chance: Double = entryChance(mid.subtract(wind), diff, SPREAD * n)
        var clearance: Double =
            Math.min(
                HALF - Math.abs(mid.x - wind.x) - Math.abs(diff.x) * 0.5,
                HALF - Math.abs(mid.z - wind.z) - Math.abs(diff.z) * 0.5,
            )
        clearance =
            Math.min(
                clearance,
                Math.abs(diff.y) * 0.5 - Math.abs(y - mid.y - Math.copySign(HALF, diff.y)),
            ) - SPREAD * n
        val score: Double = if (clearance > 0.004) 1.1 + clearance else chance
        if (best == null || score > -best.error) {
            best = Intercept(wind.normalize(), age, -score)
        }
    }
    return best
}

internal fun cumulative(x: Double): Double {
    val tail: Double = Math.max(0.0, 1 - Math.abs(x))
    return if (x < 0) 0.5 * tail * tail else 1 - 0.5 * tail * tail
}

internal fun mass(offset: Double, half: Double, spread: Double): Double {
    return cumulative((offset + half) / spread) - cumulative((offset - half) / spread)
}

internal fun entryChance(mid: Vec3, diff: Vec3, spread: Double): Double {
    var chance: Double = 0.0
    for (axis in AXES) {
        val delta: Double = diff.get(axis)
        if (Math.abs(delta) < 1e-7) continue
        for (part in -1..1 step 2) {
            val face: Double = mid.get(axis) + Math.copySign(HALF, delta) + part * delta * 0.25
            var probability: Double = mass(face, Math.abs(delta) * 0.25, spread)
            for (a in AXES) {
                if (a != axis) {
                    probability *= mass(mid.get(a) + part * 0.25 * diff.get(a), HALF, spread)
                }
            }
            chance += probability
        }
    }
    return chance
}

internal fun intercept(
    velocity: Vec3,
    elapsed: Int,
    windOrigin: Vec3,
    inherited: Vec3,
): Intercept? {
    val peak: Int = apex(velocity.y)
    return entryAt(velocity, elapsed, windOrigin, inherited, peak - 1, peak + 1)
}

internal fun entryAt(
    velocity: Vec3,
    elapsed: Int,
    windOrigin: Vec3,
    inherited: Vec3,
    first: Int,
    last: Int,
): Intercept? {
    val peak: Int = (first + last) / 2
    var best: Intercept? = null
    for (t in first..last) {
        val steps: Int = t - elapsed - 1
        if (steps <= 0) continue
        val start: Vec3 = position(velocity, t - 1)
        val end: Vec3 = position(velocity, t)
        val mid: Vec3 = start.lerp(end, 0.5)
        val diff: Vec3 = end.subtract(start)
        val base: Vec3 = windOrigin.add(inherited.scale(steps.toDouble()))
        val radius: Double = 1.5 * steps
        if (Math.abs(mid.distanceTo(base) - radius) > 0.85) continue
        for (axis in AXES) {
            val delta: Double = diff.get(axis)
            if (Math.abs(delta) < 0.001) continue

            val relative: Vec3 = mid.subtract(base)
            val fixed: Double = relative.get(axis) + Math.copySign(HALF, delta)
            -(if (axis == Axis.Y) CENTER_Y else 0.0)
            val perpendicular: Vec3 = relative.with(axis, 0.0)
            val radiusSq: Double = radius * radius - fixed * fixed
            if (radiusSq < 0 || perpendicular.lengthSqr() < 1e-9) continue

            val side: Axis = if (axis == Axis.X) Axis.Z else Axis.X
            val samples: Int = if (axis != Axis.Y && Math.abs(diff.get(side)) > 0.04) 3 else 1
            val closest: Vec3 =
                perpendicular.normalize().scale(Math.sqrt(radiusSq)).with(axis, fixed)
            for (k in 0..<samples) {
                var wind: Vec3 = closest
                if (k > 0) {
                    val across: Double =
                        relative.get(side) + Math.copySign(0.15 * k, diff.get(side))
                    if (across * across >= radiusSq) continue
                    wind =
                        wind.with(side, across).with(Axis.Y, Math.sqrt(radiusSq - across * across))
                }
                val center: Vec3 = base.add(wind).add(0.0, CENTER_Y, 0.0)
                val box = AABB.ofSize(center, 2 * HALF, 2 * HALF, 2 * HALF)
                if (box.clip(start, end).isEmpty()) continue
                val chance: Double = entryChance(mid.subtract(center), diff, SPREAD * steps)
                val error: Double = 0.25 * Math.abs(t - peak) - chance
                if (best == null || error < best.error) {
                    best = Intercept(wind.scale(1 / radius), t, error)
                }
            }
        }
    }
    return best
}
