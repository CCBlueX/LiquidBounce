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
package net.ccbluex.liquidbounce.utils.aiming.aim

import net.ccbluex.liquidbounce.utils.io.resource
import net.ccbluex.liquidbounce.utils.math.sigmoid
import java.lang.Float.float16ToFloat
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.tanh

internal object HandNetwork {

    const val FEATURES = 20

    private val weights = ByteBuffer.wrap(resource("/resources/liquidbounce/aim/hand.bin").use { it.readBytes() })
        .order(ByteOrder.LITTLE_ENDIAN)
    private val hidden = weights.getInt()

    val mixtures = weights.getInt()

    private val perception = Layer(FEATURES, hidden)
    private val seen = Layer(hidden, hidden * 3)
    private val remembered = Layer(hidden, hidden * 3)
    private val intention = Layer(hidden * 2, hidden)
    private val decision = Layer(hidden, mixtures * 6 + 3)

    fun rest() = FloatArray(hidden)

    fun step(features: FloatArray, memory: FloatArray): FloatArray {
        val perceived = perception(features).activate()
        remember(perceived, memory)
        return decision(intention(perceived + memory).activate())
    }

    private fun remember(perceived: FloatArray, memory: FloatArray) {
        val fromInput = seen(perceived)
        val fromMemory = remembered(memory)
        for (i in memory.indices) {
            val reset = sigmoid(fromInput[i] + fromMemory[i])
            val keep = sigmoid(fromInput[hidden + i] + fromMemory[hidden + i])
            val new = tanh(fromInput[2 * hidden + i] + reset * fromMemory[2 * hidden + i])
            memory[i] = (1f - keep) * new + keep * memory[i]
        }
    }

    private fun FloatArray.activate() = apply {
        for (i in indices) {
            this[i] *= sigmoid(this[i])
        }
    }

    private fun read(size: Int) = FloatArray(size) { float16ToFloat(weights.getShort()) }

    private class Layer(private val inputs: Int, private val outputs: Int) {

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
