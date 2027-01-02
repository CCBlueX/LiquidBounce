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

import net.ccbluex.liquidbounce.features.module.modules.combat.automace.AutoMaceFlightPlan.Intercept
import net.minecraft.core.Direction.Axis
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3

internal fun verticalEntry(
    v: Vec3, age: Int, fire: Int, origin: Vec3, motion: Vec3, neural: Boolean = false,
): Intercept? {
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
        val chance = interceptChance(start.subtract(center), mid.subtract(wind), diff, SPREAD * n, neural)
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

private fun interceptChance(start: Vec3, mid: Vec3, step: Vec3, spread: Double, neural: Boolean): Double {
    val prior = entryChance(mid, step, spread)
    return if (neural) AutoMaceFlightModels.interceptionChance(start, step, HALF, spread, prior) else prior
}

internal fun intercept(
    velocity: Vec3,
    elapsed: Int,
    windOrigin: Vec3,
    inherited: Vec3,
    neural: Boolean = false,
): Intercept? {
    val peak: Int = apex(velocity.y)
    return entryAt(velocity, elapsed, windOrigin, inherited, peak - 1, peak + 1, neural)
}

internal fun entryAt(
    velocity: Vec3,
    elapsed: Int,
    windOrigin: Vec3,
    inherited: Vec3,
    first: Int,
    last: Int,
    neural: Boolean = false,
): Intercept? {
    val peak = (first + last) / 2
    var best: Intercept? = null
    for (tick in first..last) {
        val steps = tick - elapsed - 1
        if (steps <= 0) continue
        val start = position(velocity, tick - 1)
        val end = position(velocity, tick)
        val base = windOrigin.add(inherited.scale(steps.toDouble()))
        val window = AutoMaceEntryWindow(start, end, base, steps, neural)
        val candidate = window.intercept(tick, peak) ?: continue
        if (best == null || candidate.error < best.error) best = candidate
    }
    return best
}

private class AutoMaceEntryWindow(val start: Vec3, val end: Vec3, val base: Vec3, val steps: Int, val neural: Boolean) {
    private val mid = start.lerp(end, 0.5)
    private val diff = end.subtract(start)
    private val relative = mid.subtract(base)
    private val radius = 1.5 * steps

    fun intercept(tick: Int, peak: Int): Intercept? {
        if (Math.abs(mid.distanceTo(base) - radius) > 0.85) return null
        var best: Vec3? = null
        var chance = Double.NEGATIVE_INFINITY
        for (axis in AXES) {
            val candidate = sampleFace(axis) ?: continue
            if (candidate.second > chance) {
                best = candidate.first
                chance = candidate.second
            }
        }
        return best?.let { Intercept(it.scale(1 / radius), tick, 0.25 * Math.abs(tick - peak) - chance) }
    }

    private fun sampleFace(axis: Axis): Pair<Vec3, Double>? {
        val delta = diff.get(axis)
        if (Math.abs(delta) < 0.001) return null
        val centerY = if (axis == Axis.Y) CENTER_Y else 0.0
        val fixed = relative.get(axis) + Math.copySign(HALF, delta) - centerY
        val perpendicular = relative.with(axis, 0.0)
        val radiusSq = radius * radius - fixed * fixed
        if (radiusSq < 0 || perpendicular.lengthSqr() < 1e-9) return null
        val side = if (axis == Axis.X) Axis.Z else Axis.X
        val samples = if (axis != Axis.Y && Math.abs(diff.get(side)) > 0.04) 3 else 1
        val closest = perpendicular.normalize().scale(Math.sqrt(radiusSq)).with(axis, fixed)
        var best: Vec3? = null
        var chance = Double.NEGATIVE_INFINITY
        for (k in 0..<samples) {
            val wind = if (k == 0) closest else sideSample(side, k, radiusSq, closest) ?: continue
            val score = chanceAt(wind)
            if (score > chance) {
                chance = score
                best = wind
            }
        }
        return best?.let { it to chance }
    }

    private fun sideSample(side: Axis, sample: Int, radiusSq: Double, closest: Vec3): Vec3? {
        val across = relative.get(side) + Math.copySign(0.15 * sample, diff.get(side))
        if (across * across >= radiusSq) return null
        return closest.with(side, across).with(Axis.Y, Math.sqrt(radiusSq - across * across))
    }

    private fun chanceAt(wind: Vec3): Double {
        val center = base.add(wind).add(0.0, CENTER_Y, 0.0)
        val box = AABB.ofSize(center, 2 * HALF, 2 * HALF, 2 * HALF)
        if (box.clip(start, end).isEmpty()) return Double.NEGATIVE_INFINITY
        return interceptChance(start.subtract(center), mid.subtract(center), diff, SPREAD * steps, neural)
    }
}
