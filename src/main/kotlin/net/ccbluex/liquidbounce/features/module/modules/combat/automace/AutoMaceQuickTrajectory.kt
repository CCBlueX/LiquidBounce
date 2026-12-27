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

import net.ccbluex.liquidbounce.features.module.modules.combat.automace.AutoMaceFlightPlan.JumpShot
import net.minecraft.core.Direction.Axis
import net.minecraft.world.phys.Vec3

internal fun quick(target: Vec3, inherited: Vec3): AutoMaceFlightPlan? {
    return quick(target, inherited, 3, Vec3.ZERO, true)
}

internal fun quick(
    target: Vec3,
    inherited: Vec3,
    earliest: Int,
    origin: Vec3,
    canJump: Boolean,
): AutoMaceFlightPlan? {
    return quick(target, inherited, earliest, origin, canJump, false)
}

internal fun quick(
    target: Vec3,
    inherited: Vec3,
    earliest: Int,
    origin: Vec3,
    canJump: Boolean,
    close: Boolean,
): AutoMaceFlightPlan? {
    val flat: Vec3 = target.with(Axis.Y, 0.0)
    var best: AutoMaceFlightPlan? = null
    var cost: Double = Double.POSITIVE_INFINITY
    for (t in Math.max(8, ((flat.length() / 1.5)).toInt())..75) {
        if (!(t < cost)) break
        val horizontal: Vec3 = flat.scale(1 / travel(t)).subtract(inherited.with(Axis.Y, 0.0))
        val y2: Double = 2.25 - horizontal.lengthSqr()
        if (y2 <= 0) continue
        val shot: Vec3 = horizontal.with(Axis.Y, Math.sqrt(y2))
        val v: Vec3 = shot.add(inherited)
        val jump =
            if (canJump) {
                atTick(v, target, earliest, origin, t, close)
            } else {
                runningAt(
                    v,
                    target,
                    earliest,
                    inherited.scale(earliest.toDouble()),
                    inherited,
                    t,
                )
            }
        if (jump == null || close && !closeRelease(jump.fireAt)) continue
        val score: Double = hitCost(v, target, jump, close)
        if (score < cost) {
            cost = score
            best = AutoMaceFlightPlan(shot.scale(1 / 1.5), t, position(v, t))
        }
    }
    return best
}

internal fun quickShot(v: Vec3, target: Vec3, elapsed: Int, origin: Vec3): JumpShot? {
    return quickShot(v, target, elapsed, origin, null)
}

internal fun quickShot(v: Vec3, target: Vec3, elapsed: Int, origin: Vec3, drift: Vec3?): JumpShot? {
    return quickShot(v, target, elapsed, origin, drift, false)
}

internal fun quickShot(
    v: Vec3,
    target: Vec3,
    elapsed: Int,
    origin: Vec3,
    drift: Vec3?,
    close: Boolean,
): JumpShot? {
    var best: JumpShot? = null
    var cost: Double = Double.POSITIVE_INFINITY
    for (t in elapsed + 2..75) {
        if (!(t < cost)) break
        val jump =
            if (drift == null) {
                atTick(v, target, elapsed, origin, t, close)
            } else {
                runningAt(v, target, elapsed, origin, drift, t)
            }
        if (jump == null || close && !closeRelease(jump.fireAt)) continue
        val score: Double = hitCost(v, target, jump, close)
        if (score < cost) {
            cost = score
            best = jump
        }
    }
    return best
}

internal fun hitCost(v: Vec3, target: Vec3, jump: JumpShot, close: Boolean): Double {
    val age: Int = jump.shot.age
    val offset: Vec3 = position(v, age).subtract(target)

    return age + Math.sqrt(25 * (offset.y - 3)) + 2 * offset.horizontalDistance()
    +(if (close) 120 else 40) * Math.max(0.0, 1 + jump.shot.error)
}

internal fun atTick(
    v: Vec3,
    target: Vec3,
    elapsed: Int,
    initialOrigin: Vec3,
    t: Int,
    close: Boolean,
): JumpShot? {
    var origin = initialOrigin
    val end: Vec3 = position(v, t)
    if (end.y < Math.max(4.0, target.y + 5) || end.subtract(target).horizontalDistance() >= 2) {
        return null
    }
    val mid: Vec3 = position(v, t - 1).lerp(end, 0.5)
    var best: JumpShot? = null
    var motion: Vec3 = Vec3.ZERO
    for (j in 0..5) {
        if (j > 0) {
            motion = if (j == 1) Vec3(0.0, 0.42f.toDouble(), 0.0) else nextMotion(motion, false)
            origin = origin.add(motion)
        }
        val aim: Vec3 = mid.subtract(origin)
        val dot: Double = aim.dot(motion)
        val a: Double = 2.25 - motion.lengthSqr()
        val steps: Int =
            (Math.round((Math.sqrt(dot * dot + a * aim.lengthSqr()) - dot) / a)).toInt()
        val fire: Int = t - steps - 1
        if (fire - j < elapsed || close && !closeRelease(fire)) continue
        val shot = entryAt(v, fire, origin, motion, t, t)
        if (shot != null && (best == null || shot.error < best.shot.error)) {
            best = JumpShot(if (j == 0) -1 else fire - j, fire, origin, motion, shot)
        }
    }
    return best
}

internal fun runningAt(
    v: Vec3,
    target: Vec3,
    elapsed: Int,
    origin: Vec3,
    motion: Vec3,
    t: Int,
): JumpShot? {
    val end: Vec3 = position(v, t)
    if (end.y < Math.max(4.0, target.y + 5) || end.subtract(target).horizontalDistance() >= 2) {
        return null
    }
    val mid: Vec3 = position(v, t - 1).lerp(end, 0.5)
    val relative: Vec3 = mid.subtract(origin).subtract(motion.scale((t - 1 - elapsed).toDouble()))
    val fire: Int = t - 1 - (Math.round(relative.length() / 1.5)).toInt()
    if (fire < elapsed) return null
    val from: Vec3 = origin.add(motion.scale((fire - elapsed).toDouble()))
    val shot = entryAt(v, fire, from, motion, t, t)
    return if (shot == null) null else JumpShot(-1, fire, from, motion, shot)
}
