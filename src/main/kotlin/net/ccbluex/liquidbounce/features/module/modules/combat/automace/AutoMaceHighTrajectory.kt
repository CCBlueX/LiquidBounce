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
import net.ccbluex.liquidbounce.features.module.modules.combat.automace.AutoMaceFlightPlan.JumpShot
import net.minecraft.core.Direction.Axis
import net.minecraft.world.phys.Vec3

internal fun airborne(
    target: Vec3,
    inherited: Vec3,
    next: Vec3,
    landingAge: Int,
): AutoMaceFlightPlan? {
    val flat: Vec3 = target.with(Axis.Y, 0.0)
    val axis: Vec3 = flat.normalize()
    val windMotion: Vec3 = nextMotion(next, false)
    val origin: Vec3 = next.add(windMotion)
    var best: AutoMaceFlightPlan? = null
    var cost: Double = Double.POSITIVE_INFINITY
    for (age in 6..<Math.min(landingAge - 1, 38)) {
        for (step in -6..6) {
            val horizontal: Vec3 =
                flat
                    .add(axis.scale(step * 0.25))
                    .scale(1 / travel(age))
                    .subtract(inherited.with(Axis.Y, 0.0))
            val y2: Double = 2.25 - horizontal.lengthSqr()
            if (y2 <= 0) continue
            val shot: Vec3 = horizontal.with(Axis.Y, Math.sqrt(y2))
            val velocity: Vec3 = shot.add(inherited)
            val end: Vec3 = position(velocity, age)
            if (end.y < target.y + 6) continue
            val catchShot = entryAt(velocity, 2, origin, windMotion, age, age)
            if (catchShot == null) continue
            val score: Double =
                age + Math.abs(step) * 0.45 + 55 * (1 + Math.max(-1.0, catchShot.error))
            if (score < cost) {
                cost = score
                best = AutoMaceFlightPlan(shot.scale(1 / 1.5), age, end)
            }
        }
    }
    return best
}

internal fun airShot(
    v: Vec3,
    target: Vec3,
    elapsed: Int,
    origin: Vec3,
    inherited: Vec3,
    landingAge: Int,
    neural: Boolean = false,
): Intercept? {
    var best: Intercept? = null
    for (age in elapsed + 2..<Math.min(landingAge - 1, 38)) {
        val offset: Vec3 = position(v, age).subtract(target)
        if (offset.y < 5 || offset.horizontalDistance() > 2.5) continue
        val shot = entryAt(v, elapsed, origin, inherited, age, age, neural)
        if (shot != null && (best == null || shot.error < best.error)) best = shot
    }
    return best
}

internal fun highCatch(v: Vec3, landingAge: Int, floor: Vec3): JumpShot? {
    val peak = apex(v.y)
    val peakRise = position(v, peak).y - floor.y
    val minY = floor.y + (if (floor.y < -2) 41 * MIN_HEIGHT - 1.62 else MIN_HEIGHT * peakRise)
    var best: JumpShot? = null
    for (tick in maxOf(landingAge + 2, 2)..peak + 65) {
        val start = position(v, tick - 1)
        val end = position(v, tick)
        if (tick > peak && end.y < minY) break
        val dy = end.y - start.y
        if (start.y < minY || Math.abs(dy) < 0.18) continue
        val aim = start.lerp(end, 0.5).add(0.0, Math.copySign(HALF, dy) - CENTER_Y, 0.0)
        val candidate = highCatchAtTick(v, tick, landingAge, floor, aim) ?: continue
        if (best == null || candidate.shot.error < best.shot.error) best = candidate
    }
    return best
}

private fun highCatchAtTick(v: Vec3, tick: Int, landingAge: Int, floor: Vec3, aim: Vec3): JumpShot? {
    var origin = floor
    var motion = Vec3.ZERO
    var best: JumpShot? = null
    for (jumpTicks in 0..5) {
        motion = jumpMotion(jumpTicks, motion)
        origin = origin.add(motion)
        val duration = shotTravelTicks(aim.subtract(origin), motion)
        val fire = tick - duration - 1
        if (duration < 1 || fire - jumpTicks < landingAge) continue
        val shot = verticalEntry(v, tick, fire, origin, motion) ?: continue
        if (best == null || shot.error < best.shot.error) {
            best = JumpShot(if (jumpTicks == 0) -1 else fire - jumpTicks, fire, origin, motion, shot)
        }
    }
    return best
}

internal fun forCatch(target: Vec3, movement: Vec3): AutoMaceFlightPlan? {

    val peak: Int = apex(1.5 + movement.y)
    val t: Int = peak + (if (movement.y > 0.4) 49 else 21)
    val offset = target.with(Axis.Y, 0.0)
    return solve(offset.scale(travel(peak) / travel(t)), movement)
}

internal fun approach(target: Vec3, inherited: Vec3): AutoMaceFlightPlan? {
    val flat: Vec3 = target.with(Axis.Y, 0.0)
    var best: Double = 1.2
    var result: AutoMaceFlightPlan? = null
    for (t in 2..70) {
        val distance: Double = travel(t)
        val y: Double = (target.y + 1.2 + TERMINAL * (t - distance)) / distance - inherited.y
        if (Math.abs(y) >= 1.5) continue
        val horizontal: Vec3 = flat.scale(1 / distance).subtract(inherited.with(Axis.Y, 0.0))
        val shot: Vec3 = horizontal.normalize().scale(Math.sqrt(2.25 - y * y)).with(Axis.Y, y)
        val end: Vec3 = position(shot.add(inherited), t)
        val miss: Double = end.subtract(target).horizontalDistance()
        if (miss >= best) continue
        best = miss
        result = AutoMaceFlightPlan(shot.scale(1 / 1.5), t, end)
        if (miss < 0.45) break
    }
    return result
}

internal fun closeRelease(elapsed: Int): Boolean {
    return elapsed >= 8 && elapsed <= 14
}
