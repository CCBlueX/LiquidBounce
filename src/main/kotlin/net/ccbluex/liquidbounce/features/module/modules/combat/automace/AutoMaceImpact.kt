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

import net.minecraft.world.phys.Vec3

internal fun needsClutch(
    peakY: Double,
    windImpactY: Double,
    landingY: Double,
    safe: Double,
    multiplier: Double,
): Boolean {
    val drop: Double = Math.min(peakY, windImpactY) - landingY
    return (drop + 1e-6 - safe) * multiplier >= 1
}

internal fun clutchWindow(
    initialHeight: Double,
    eyeHeight: Double,
    inheritedY: Double,
    initialNextY: Double,
): Boolean {
    var height = initialHeight
    var nextY = initialNextY

    val steps: Int = (Math.ceil((height + eyeHeight) / (1.5 - inheritedY))).toInt()
    if (steps > 4) return false
    for (tick in 0..<steps) {
        height += nextY
        nextY = (nextY - 0.08) * 0.98f
    }
    return height + nextY <= 0.15
}

internal fun preferEmpty(
    ticks: Int,
    swordDelay: Double,
    emptyDelay: Double,
    charge: Double,
    empty: Boolean,
): Boolean {

    val afterSwitch: Double = Math.max(0.0, ticks - 0.5)
    if (empty) return afterSwitch < swordDelay
    val sword: Double = Math.min(1.0, charge + ticks / swordDelay)
    return Math.min(1.0, afterSwitch / emptyDelay) > sword
}

internal fun arrived(eye: Vec3, launch: Vec3, destination: Vec3): Boolean {
    return eye.subtract(launch).subtract(destination).horizontalDistance() < 6
}
