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

import net.ccbluex.liquidbounce.features.module.modules.combat.automace.AutoMaceFlightPlan.Landing
import net.minecraft.world.phys.Vec3

internal fun jumpMotion(ticks: Int, previous: Vec3): Vec3 = when (ticks) {
    0 -> Vec3.ZERO
    1 -> Vec3(0.0, 0.42f.toDouble(), 0.0)
    else -> nextMotion(previous, false)
}

internal fun shotTravelTicks(offset: Vec3, motion: Vec3): Int {
    val dot = offset.dot(motion)
    val a = 2.25 - motion.lengthSqr()
    return Math.round((Math.sqrt(dot * dot + a * offset.lengthSqr()) - dot) / a).toInt()
}

internal fun travel(t: Int): Double {
    return DRAG * (1 - Math.pow(DRAG, (t).toDouble())) / (1 - DRAG)
}

internal fun position(initialVelocity: Vec3, t: Int): Vec3 {
    val travel: Double = travel(t)
    return initialVelocity.scale(travel).add(0.0, -0.1 - TERMINAL * (t - travel), 0.0)
}

internal fun initialVelocity(observed: Vec3, ticks: Int): Vec3 {
    return observed
        .add(0.0, TERMINAL, 0.0)
        .scale(1 / Math.pow(DRAG, (ticks).toDouble()))
        .add(0.0, -TERMINAL, 0.0)
}

internal fun apex(vy: Double): Int {
    return if (vy <= 0) {
        0
    } else {
        (Math.floor(Math.log(TERMINAL / (vy + TERMINAL)) / Math.log(DRAG))).toInt()
    }
}

internal fun nextMotion(motion: Vec3, grounded: Boolean): Vec3 {
    return if (grounded) {
        Vec3(motion.x * 0.546, 0.0, motion.z * 0.546)
    } else {
        airMotion(motion, 0.08)
    }
}

internal fun airMotion(motion: Vec3, gravity: Double): Vec3 {
    return motion
        .multiply(0.91f.toDouble(), 0.98f.toDouble(), 0.91f.toDouble())
        .add(0.0, -gravity * 0.98f, 0.0)
}

internal fun landing(
    origin: Vec3,
    initialNext: Vec3,
    initialHeight: Double,
    elapsed: Int,
): Landing? {
    var next = initialNext
    var height = initialHeight
    var floor: Vec3 = origin.add(0.0, -height, 0.0)
    for (i in 1..36) {
        floor = floor.add(next.x, 0.0, next.z)
        height += next.y
        if (height <= 0) return Landing(elapsed + i, floor)
        next = nextMotion(next, false)
    }
    return null
}
