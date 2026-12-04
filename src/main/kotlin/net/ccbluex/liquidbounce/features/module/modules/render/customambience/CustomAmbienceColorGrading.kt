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

package net.ccbluex.liquidbounce.features.module.modules.render.customambience

import com.mojang.blaze3d.buffers.Std140Builder
import com.mojang.blaze3d.pipeline.RenderTarget
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.renderpearl.api.buffers.GpuBufferSlice
import com.mojang.renderpearl.api.pipeline.RenderPipeline
import com.mojang.renderpearl.api.textures.FilterMode
import com.mojang.renderpearl.api.textures.GpuTextureView
import net.ccbluex.liquidbounce.LiquidBounce
import net.ccbluex.liquidbounce.config.types.group.ToggleableValueGroup
import net.ccbluex.liquidbounce.event.events.WorldRenderEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.render.ClientRenderPipelines
import net.ccbluex.liquidbounce.render.ClientUniformDefine
import net.ccbluex.liquidbounce.render.createRenderPass
import net.ccbluex.liquidbounce.render.engine.LazyRenderTargetHolder
import net.ccbluex.liquidbounce.render.engine.type.Color4b
import net.ccbluex.liquidbounce.render.setPipeline
import net.ccbluex.liquidbounce.utils.kotlin.EventPriorityConvention.FIRST_PRIORITY
import net.ccbluex.liquidbounce.utils.math.toRadians
import net.ccbluex.liquidbounce.utils.render.copyFrom
import net.ccbluex.liquidbounce.utils.render.writeStd140
import net.minecraft.client.renderer.MappableRingBuffer
import org.joml.Vector3f
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sin

object CustomAmbienceColorGrading : ToggleableValueGroup(ModuleCustomAmbience, "ColorGrading", false) {

    private val brightness by float("Brightness", 0f, -0.5f..0.5f)
    private val contrast by float("Contrast", 1f, 0f..2f)
    private val exposure by float("Exposure", 0f, -3f..3f)
    private val saturation by float("Saturation", 1f, 0f..2f)
    private val hue by float("Hue", 0f, -180f..180f, "°")
    private val temperature by int("Temperature", 6500, 2000..12000, "K")
    private val lift by color("Lift", Color4b.WHITE.alpha(0))
    private val gamma by color("Gamma", Color4b.WHITE.alpha(0))
    private val gain by color("Gain", Color4b.WHITE.alpha(0))
    private val tonemap by boolean("Tonemap", false)

    private val source = LazyRenderTargetHolder("${LiquidBounce.CLIENT_NAME} ColorGrading", useDepth = false)
    private var uniforms: MappableRingBuffer? = null
    private var dirty = true

    init {
        for (value in containedValues) {
            value.onChanged { dirty = true }
        }
    }

    @Suppress("unused")
    private val worldRenderHandler = handler<WorldRenderEvent>(priority = FIRST_PRIORITY) { event ->
        grade(event.renderTarget, ClientRenderPipelines.ColorGrading, null)
    }

    @JvmStatic
    fun gradeHand(target: RenderTarget, depth: GpuTextureView) {
        if (running) {
            grade(target, ClientRenderPipelines.ColorGradingHand, depth)
        }
    }

    override fun onDisabled() {
        source.close()
        uniforms?.close()
        uniforms = null
    }

    private fun grade(target: RenderTarget, pipeline: RenderPipeline, depth: GpuTextureView?) {
        val copy = source.get()?.takeIf { it.width == target.width && it.height == target.height }
            ?: source.initAndGet(target.width, target.height)
        copy.colorTexture!!.copyFrom(target.colorTexture!!)

        val sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST)
        val data = uniforms()
        target.colorTextureView!!.createRenderPass({ "${LiquidBounce.CLIENT_NAME} ColorGrading" }).use { pass ->
            pass.setPipeline(pipeline)
            pass.setUniform("InSampler", copy.colorTextureView, sampler)
            depth?.let { pass.setUniform("DepthSampler", it, sampler) }
            pass.setUniform(ClientUniformDefine.COLOR_GRADING.uboName, data)
            pass.draw(3, 1, 0, 0)
        }
    }

    private fun uniforms(): GpuBufferSlice {
        val buffers = uniforms ?: ClientUniformDefine.COLOR_GRADING.createRingBuffer().also {
            uniforms = it
            dirty = true
        }

        if (dirty) {
            dirty = false
            buffers.rotate()
            val light = kelvin(temperature).div(kelvin(6500))
            val balance = light.mul(2f.pow(exposure) / light.dot(0.2126f, 0.7152f, 0.0722f))
            val angle = hue.toRadians()
            buffers.currentBuffer().slice().writeStd140 {
                putVec3(balance)
                putFloat(if (tonemap) 1f else 0f)
                putVec3(lift) { it * 0.5f }
                putFloat(brightness)
                putVec3(gamma) { 2f.pow(-it) }
                putFloat(contrast)
                putVec3(gain) { 2f.pow(it) }
                putFloat(saturation)
                putVec2(cos(angle) - 1f, sin(angle))
            }
        }

        return buffers.currentBuffer().slice()
    }

    private inline fun Std140Builder.putVec3(color: Color4b, shift: (Float) -> Float) {
        val strength = color.a / 255f
        putVec3(
            shift(strength * (color.r / 127.5f - 1f)),
            shift(strength * (color.g / 127.5f - 1f)),
            shift(strength * (color.b / 127.5f - 1f)),
        )
    }

    private fun kelvin(temperature: Int): Vector3f {
        val t = temperature / 100f
        val red = if (t <= 66f) 255f else 329.69873f * (t - 60f).pow(-0.13320476f)
        val green = if (t <= 66f) 99.4708f * ln(t) - 161.11957f else 288.12216f * (t - 60f).pow(-0.07551485f)
        val blue = if (t >= 66f) 255f else 138.51773f * ln(t - 10f) - 305.04480f
        return Vector3f((red / 255f).pow(2.2f), (green / 255f).pow(2.2f), (blue / 255f).pow(2.2f))
    }

}
