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

import net.ccbluex.liquidbounce.features.module.modules.combat.automace.AutoMaceFlightPlan.Boost
import net.ccbluex.liquidbounce.features.module.modules.combat.automace.AutoMaceFlightPlan.Candidate
import net.ccbluex.liquidbounce.features.module.modules.combat.automace.AutoMaceFlightPlan.JumpShot
import net.ccbluex.liquidbounce.features.module.modules.combat.automace.AutoMaceFlightPlan.Landing
import net.minecraft.world.phys.Vec3

internal fun solve(offset: Vec3, inherited: Vec3): AutoMaceFlightPlan? {
    var t: Int = apex(1.5 + inherited.y)
    for (i in 0..<5) {
        if (!(t > 0)) break
        val x: Double = offset.x / travel(t) - inherited.x
        val z: Double = offset.z / travel(t) - inherited.z
        val vertical: Double = 2.25 - x * x - z * z
        if (vertical <= 0) return null
        val shot: Vec3 = Vec3(x, Math.sqrt(vertical), z)
        val velocity: Vec3 = shot.add(inherited)
        val next: Int = apex(velocity.y)
        if (next == t) {
            return AutoMaceFlightPlan(shot.scale(1 / 1.5), t, position(velocity, t))
        }
        t = next
    }
    return null
}

internal fun choose(
    target: Vec3,
    movement: Vec3,
    next: Vec3,
    grounded: Boolean,
): AutoMaceFlightPlan? {
    val candidate = search(target, movement, next, grounded)
    return if (candidate == null) null else candidate.plan
}

internal fun boost(
    initialTarget: Vec3,
    initialMovement: Vec3,
    initialNext: Vec3,
    initialHeight: Double,
    maxWait: Int,
): Boost? {
    var target = initialTarget
    var movement = initialMovement
    var next = initialNext
    var height = initialHeight
    var best: Boost? = null
    var score: Double = Double.POSITIVE_INFINITY
    val simulateJump: Boolean = height > 0
    for (i in 0..maxWait) {
        if (!(movement.y > 0)) break
        val early = search(target, movement, next, false)
        if (early != null && early.cost < score) {
            best = Boost(i, early.plan)
            score = early.cost
        }
        val floor: Landing? = if (simulateJump) landing(Vec3.ZERO, next, height, 0) else null
        val axis: Vec3 = Vec3(target.x, 0.0, target.z).normalize()
        for (step in 0..26) {
            if (!(floor != null)) break
            val extra: Double = step * 0.25
            val plan = solve(target.add(axis.scale(extra)), movement)
            if (plan == null) continue
            val v: Vec3 = plan.pearl.scale(1.5).add(movement)
            val jump = jumpShot(v, floor.age, floor.eye)
            if (jump == null) continue

            var cost: Double = 0.5 * jump.shot.error + extra * extra * 0.0007
            for (side in -1..1 step 2) {
                val sample = jumpShot(v.add(0.0, side * SPREAD * 0.5, 0.0), floor.age, floor.eye)
                if (sample != null) cost += 0.25 * sample.shot.error
            }
            if (cost < score) {
                score = cost
                best = Boost(i, plan)
            }
        }
        height += next.y
        target = target.subtract(next)
        movement = next
        next = nextMotion(next, false)
    }
    return best
}

internal fun jumpShot(velocity: Vec3, landingAge: Int, floorEye: Vec3): JumpShot? {
    var best: JumpShot? = null
    for (wait in 0..4) {
        var origin: Vec3 = floorEye
        var motion: Vec3 = Vec3(0.0, 0.42f.toDouble(), 0.0)
        for (tick in 1..3) {
            origin = origin.add(motion)
            val fire: Int = landingAge + wait + tick
            val shot = intercept(velocity, fire, origin, motion)
            if (
                shot != null &&
                    shot.age == apex(velocity.y) &&
                    (best == null || shot.error < best.shot.error)
            ) {
                best = JumpShot(landingAge + wait, fire, origin, motion, shot)
            }
            motion = nextMotion(motion, false)
        }
    }
    return best
}

internal fun search(
    target: Vec3,
    movement: Vec3,
    next: Vec3,
    grounded: Boolean,
): Candidate? {
    val axis: Vec3 = Vec3(target.x, 0.0, target.z).normalize()
    var best: AutoMaceFlightPlan? = null
    var score: Double = Double.POSITIVE_INFINITY
    for (step in -8..(if (grounded) 16 else 21)) {
        val correction: Double = 0.25 * step
        if (target.horizontalDistance() + correction < 0.5) continue
        val plan = solve(target.add(axis.scale(correction)), movement)
        if (plan == null) continue
        val velocity: Vec3 = plan.pearl.scale(1.5).add(movement)
        var displacement: Vec3 = Vec3.ZERO
        var motion: Vec3 = next
        for (dt in 1..(if (grounded) 26 else 16)) {
            displacement = displacement.add(motion)
            if (dt >= 4) {
                val shot = intercept(velocity, dt, displacement, motion)
                if (shot != null) {
                    val value: Double = shot.error + correction * correction * 0.0006
                    if (value < score) {
                        best = plan
                        score = value
                    }
                }
            }
            motion = nextMotion(motion, grounded)
        }
    }
    return if (best == null) null else Candidate(best, score)
}
