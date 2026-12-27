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
): Intercept? {
    var best: Intercept? = null
    for (age in elapsed + 2..<Math.min(landingAge - 1, 38)) {
        val offset: Vec3 = position(v, age).subtract(target)
        if (offset.y < 5 || offset.horizontalDistance() > 2.5) continue
        val shot = entryAt(v, elapsed, origin, inherited, age, age)
        if (shot != null && (best == null || shot.error < best.error)) best = shot
    }
    return best
}

internal fun highCatch(v: Vec3, landingAge: Int, floor: Vec3): JumpShot? {
    val peak: Int = apex(v.y)

    val peakRise: Double = position(v, peak).y - floor.y
    val minY: Double =
        floor.y + (if (floor.y < -2) 41 * MIN_HEIGHT - 1.62 else MIN_HEIGHT * peakRise)
    var best: JumpShot? = null
    for (t in Math.max(landingAge + 2, 2)..peak + 65) {
        val start: Vec3 = position(v, t - 1)
        val end: Vec3 = position(v, t)
        if (t > peak && end.y < minY) break
        if (start.y < minY || Math.abs(end.y - start.y) < 0.18) continue
        var origin: Vec3 = floor
        var motion: Vec3 = Vec3.ZERO
        for (j in 0..5) {
            if (j > 0) {
                motion =
                    if (j == 1) {
                        Vec3(0.0, 0.42f.toDouble(), 0.0)
                    } else {
                        nextMotion(motion, false)
                    }
                origin = origin.add(motion)
            }
            val aim: Vec3 =
                start
                    .lerp(end, 0.5)
                    .add(0.0, Math.copySign(HALF, end.y - start.y) - CENTER_Y, 0.0)
                    .subtract(origin)

            val dot: Double = aim.dot(motion)
            val a: Double = 2.25 - motion.lengthSqr()
            val n: Int =
                (Math.round((Math.sqrt(dot * dot + a * aim.lengthSqr()) - dot) / a)).toInt()
            val fire: Int = t - n - 1
            if (n < 1 || fire - j < landingAge) continue
            val shot = verticalEntry(v, t, fire, origin, motion)
            if (shot != null && (best == null || shot.error < best.shot.error)) {
                best = JumpShot(if (j == 0) -1 else fire - j, fire, origin, motion, shot)
            }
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
