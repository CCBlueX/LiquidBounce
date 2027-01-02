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
package net.ccbluex.liquidbounce.utils.clicking

import it.unimi.dsi.fastutil.longs.LongList
import net.ccbluex.fastutil.mapToFloatArray
import net.ccbluex.liquidbounce.utils.io.resource
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Random
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToLong
import kotlin.math.tanh

internal class ModelClickTiming private constructor(model: String) : ClickTiming {

    companion object {
        private const val HISTORY = 8

        val BUTTERFLY = ModelClickTiming("butterfly")
        val JITTER = ModelClickTiming("jitter")
    }

    private val weights = resource("/resources/liquidbounce/clicking/$model.bin")
        .use { ByteBuffer.wrap(it.readBytes()) }
        .order(ByteOrder.LITTLE_ENDIAN)
        .asFloatBuffer()

    private val mean = read(HISTORY + 2)
    private val scale = read(mean.size)
    private val first = Layer(mean.size, 32)
    private val second = Layer(32, 32)
    private val last = Layer(32, 48)

    override fun nextInterval(recent: LongList, comboMs: Long, cps: IntRange, random: Random): Long {
        val hidden = first(features(recent, comboMs)).mapToFloatArray { tanh(it) }
        val scores = last(second(hidden).mapToFloatArray { tanh(it) })
        val highest = scores.max()
        val odds = scores.mapToFloatArray { exp(it - highest) }

        var pick = random.nextFloat() * odds.sum()
        var bin = 0
        while (bin < odds.lastIndex && pick >= odds[bin]) {
            pick -= odds[bin++]
        }
        return (20f * 20f.pow((bin + random.nextFloat()) / odds.size)).roundToLong()
    }

    private fun features(recent: LongList, comboMs: Long) = FloatArray(mean.size) { index ->
        val value = when (index) {
            HISTORY -> recent.size.coerceAtMost(HISTORY) / HISTORY.toFloat()
            HISTORY + 1 -> comboMs / 1000f
            else -> ln(recent.getOrElse(recent.size - HISTORY + index) { 100L }.toFloat())
        }
        ((value - mean[index]) / scale[index]).coerceIn(-8f, 8f)
    }

    private fun read(size: Int) = FloatArray(size).also { weights.get(it) }

    private inner class Layer(private val inputs: Int, private val outputs: Int) {

        private val weight = read(inputs * outputs)
        private val bias = read(outputs)

        operator fun invoke(input: FloatArray) = bias.copyOf().also { sums ->
            for (i in 0 until inputs) {
                val value = input[i]
                for (row in 0 until outputs) {
                    sums[row] += weight[i * outputs + row] * value
                }
            }
        }

    }

}
