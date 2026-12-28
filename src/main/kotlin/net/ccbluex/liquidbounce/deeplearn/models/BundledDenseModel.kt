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
package net.ccbluex.liquidbounce.deeplearn.models

import ai.djl.Model
import ai.djl.ndarray.types.DataType
import ai.djl.ndarray.types.Shape
import ai.djl.nn.Activation
import ai.djl.nn.SequentialBlock
import ai.djl.nn.core.Linear
import net.ccbluex.liquidbounce.deeplearn.DeepLearningEngine
import net.ccbluex.liquidbounce.deeplearn.translators.FloatArrayInAndOutTranslator
import net.ccbluex.liquidbounce.utils.client.clientLogger
import java.io.DataInputStream

private const val FILE_MAGIC = 0x4c424631 // LBF1

/** A bundled dense network with standardized inputs, ReLU hidden layers and a linear output. */
internal class BundledDenseModel(
    private val name: String,
    private val inputSize: Int,
    private val outputSize: Int,
) {
    private val logger = clientLogger("AI/$name")
    private val inference by lazy {
        runCatching(::load).onFailure { logger.warn("Failed to load model", it) }.getOrNull()
    }

    fun predict(input: FloatArray): FloatArray? {
        if (!DeepLearningEngine.isInitialized) return null
        return inference?.predict(input)
    }

    private fun load(): Inference {
        val resource = checkNotNull(javaClass.getResourceAsStream("/resources/liquidbounce/models/$name.lbf"))
        return DataInputStream(resource.buffered()).use { input ->
            require(input.readInt() == FILE_MAGIC) { "Unsupported dense model format" }
            val count = input.readInt()
            require(count in 2..6) { "Invalid dense model layer count" }
            val widths = IntArray(count) { input.readInt().also { require(it in 1..256) } }
            require(widths.first() == inputSize && widths.last() == outputSize) { "Invalid dense model shape" }
            val mean = input.readVector(inputSize)
            val inverseStd = input.readVector(inputSize)
            require(inverseStd.all { it > 0f }) { "Invalid dense model input scaling" }

            val model = Model.newInstance(name)
            try {
                val block = SequentialBlock()
                val layers = widths.drop(1).mapIndexed { index, width ->
                    Linear.builder().setUnits(width.toLong()).build().also { layer ->
                        block.add(layer)
                        if (index < count - 2) block.add(Activation.reluBlock())
                    }
                }
                model.block = block
                block.initialize(model.ndManager, DataType.FLOAT32, Shape(1L, inputSize.toLong()))
                for ((index, layer) in layers.withIndex()) {
                    val parameters = layer.parameters
                    parameters["weight"].array.set(input.readVector(widths[index] * widths[index + 1]))
                    parameters["bias"].array.set(input.readVector(widths[index + 1]))
                }
                require(input.read() == -1) { "Trailing data in dense model" }
                Inference(model, mean, inverseStd)
            } catch (error: Exception) {
                model.close()
                throw error
            }
        }
    }

    private inner class Inference(
        private val model: Model,
        private val mean: FloatArray,
        private val inverseStd: FloatArray,
    ) {
        private val predictor = model.newPredictor(FloatArrayInAndOutTranslator)
        private var failed = false

        @Synchronized
        fun predict(input: FloatArray): FloatArray? {
            if (failed || input.size != inputSize || input.any { !it.isFinite() }) return null
            val standardized = FloatArray(inputSize) { (input[it] - mean[it]) * inverseStd[it] }
            return runCatching { predictor.predict(standardized) }.onFailure { error ->
                failed = true
                predictor.close()
                model.close()
                logger.warn("Model prediction failed", error)
            }.getOrNull()?.takeIf { it.size == outputSize && it.all(Float::isFinite) }
        }
    }

    private fun DataInputStream.readVector(size: Int) = FloatArray(size) {
        readFloat().also { require(it.isFinite()) { "Non-finite dense model coefficient" } }
    }
}
