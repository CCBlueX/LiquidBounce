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

package net.ccbluex.liquidbounce.utils.math

import kotlin.math.abs
import kotlin.math.exp

private const val INV_SQRT_2 = 0.7071067811865475

fun boxGaussianProb(delta: Double, halfExtent: Double, sigma: Double): Double {
    val inv = INV_SQRT_2 / maxOf(sigma, 1.0E-4)
    return 0.5 * (erf((delta + halfExtent) * inv) - erf((delta - halfExtent) * inv))
}

fun erf(x: Double): Double {
    val ax = abs(x)
    val t = 1.0 / (1.0 + 0.3275911 * ax)
    val poly = ((((1.061405429 * t - 1.453152027) * t + 1.421413741) * t - 0.284496736) * t + 0.254829592) * t
    val ans = 1.0 - poly * exp(-ax * ax)
    return if (x >= 0.0) ans else -ans
}
