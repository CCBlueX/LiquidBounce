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
