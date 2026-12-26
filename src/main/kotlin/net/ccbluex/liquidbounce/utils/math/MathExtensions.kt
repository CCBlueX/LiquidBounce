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

@file:Suppress("NOTHING_TO_INLINE", "TooManyFunctions")

package net.ccbluex.liquidbounce.utils.math

import net.minecraft.util.Mth
import org.joml.Vector2f
import java.math.RoundingMode
import kotlin.math.exp

inline fun Float.toRadians() = this * Mth.DEG_TO_RAD
inline fun Double.toRadians() = this * Mth.DEG_TO_RAD
inline fun Float.toDegrees() = this * Mth.RAD_TO_DEG
inline fun Double.toDegrees() = this * Mth.RAD_TO_DEG

inline fun Float.floorToInt() = Mth.floor(this)
inline fun Double.floorToInt() = Mth.floor(this)
inline fun Float.ceilToInt() = Mth.ceil(this)
inline fun Double.ceilToInt() = Mth.ceil(this)

inline fun Float.fastSin() = toDouble().fastSin()
inline fun Double.fastSin() = Mth.sin(this)
inline fun Float.fastCos() = toDouble().fastCos()
inline fun Double.fastCos() = Mth.cos(this)

/**
 * @return [this] + [a] * [b]
 */
inline fun Float.fma(a: Float, b: Float) = Math.fma(a, b, this)

/**
 * @return [this] + [a] * [b]
 */
inline fun Double.fma(a: Double, b: Double) = Math.fma(a, b, this)

/**
 * Rounds the given number to the specified decimal place (the first by default).
 * For additional info see [RoundingMode#HALF_UP].
 *
 * For example ```roundToNDecimalPlaces(1234.567,decimalPlaces=1)``` will
 * return ```1234.6```.
 *
 * @see https://stackoverflow.com/a/2808648/9140494
 * @return The rounded value
 */
fun Double.roundToDecimalPlaces(decimalPlaces: Int = 1): Double =
    toBigDecimal().setScale(decimalPlaces, RoundingMode.HALF_UP).toDouble()

fun Float.roundToDecimalPlaces(decimalPlaces: Int = 1): Float =
    toBigDecimal().setScale(decimalPlaces, RoundingMode.HALF_UP).toFloat()

inline infix fun Float.vector2f(other: Float) = Vector2f(this, other)

fun Long.high32(): Int = (this shr 32).toInt()

fun Long.low32(): Int = this.toInt()

fun longFrom32(high: Int, low: Int): Long = (high.toLong() shl 32) or (low.toLong() and 0xFFFFFFFF)

/**
 * Moves towards [target] as far as an exponential decay of [rate] per second gets in [millis].
 */
fun Float.approach(target: Float, millis: Float, rate: Float) =
    this + (target - this) * (1f - exp(-millis / 1000f * rate))

fun sigmoid(x: Float) = 1f / (1f + exp(-x))

fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
    if (x >= edge1) return 1f
    if (x <= edge0) return 0f
    val t = (x - edge0) / (edge1 - edge0)
    return t * t * (3f - 2f * t)
}
