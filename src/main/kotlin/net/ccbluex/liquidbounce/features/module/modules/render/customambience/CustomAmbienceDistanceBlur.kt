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

import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.renderpearl.api.textures.FilterMode
import net.ccbluex.liquidbounce.LiquidBounce
import net.ccbluex.liquidbounce.config.types.group.ToggleableValueGroup
import net.ccbluex.liquidbounce.event.events.WorldRenderEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.render.ClientRenderPipelines
import net.ccbluex.liquidbounce.render.ClientUniformDefine
import net.ccbluex.liquidbounce.render.buffers.CachedUniform
import net.ccbluex.liquidbounce.render.createRenderPass
import net.ccbluex.liquidbounce.render.engine.LazyRenderTargetHolder
import net.ccbluex.liquidbounce.render.engine.type.Color4b
import net.ccbluex.liquidbounce.render.engine.writeKernel
import net.ccbluex.liquidbounce.render.setPipeline
import net.ccbluex.liquidbounce.utils.kotlin.EventPriorityConvention.FIRST_PRIORITY
import net.ccbluex.liquidbounce.utils.render.putVec4

object CustomAmbienceDistanceBlur : ToggleableValueGroup(ModuleCustomAmbience, "DistanceBlur", false) {

    private val distance by floatRange("Distance", 8f..48f, 0f..256f, "blocks")
    private val radius by int("Radius", 12, 1..45, "px")
    private val color by color("Color", Color4b(180, 205, 235, 0))

    private val blurTarget = LazyRenderTargetHolder("${LiquidBounce.CLIENT_NAME} DistanceBlur", useDepth = false)
    private val sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST)

    private data class Blend(val color: Color4b, val start: Float, val end: Float, val depthFar: Float)

    private val kernelUniform = CachedUniform<Int>(ClientUniformDefine.GUI_BLUR_KERNEL) { radius ->
        writeKernel(radius / 3f, radius)
    }

    private val blendUniform = CachedUniform<Blend>(ClientUniformDefine.DISTANCE_BLUR) { value ->
        putVec4(value.color)
        putVec2(value.start, value.end)
        putFloat(value.depthFar)
    }

    @Suppress("unused")
    private val worldRenderHandler = handler<WorldRenderEvent>(priority = FIRST_PRIORITY) { event ->
        val target = event.renderTarget
        val depth = target.depthTextureView ?: return@handler
        val depthFar = mc.gameRenderer.gameRenderState().levelRenderState.cameraRenderState.depthFar
        val kernel = kernelUniform.get(radius)
        val blend = blendUniform.get(Blend(color, distance.start, distance.endInclusive, depthFar))
        val blurred = blurTarget.initAndGet(target.width, target.height)

        blurred.createRenderPass({ "Distance blur H pass" }).use { pass ->
            pass.setPipeline(ClientRenderPipelines.GuiBlurH)
            pass.setUniform("texture0", target.colorTextureView, sampler)
            pass.setUniform(ClientUniformDefine.GUI_BLUR_KERNEL.uboName, kernel)
            pass.draw(3, 1, 0, 0)
        }

        target.createRenderPass({ "Distance blur V pass" }, useDepthAttachment = false).use { pass ->
            pass.setPipeline(ClientRenderPipelines.DistanceBlur)
            pass.setUniform("texture0", blurred.colorTextureView, sampler)
            pass.setUniform("sceneDepth", depth, sampler)
            pass.setUniform(ClientUniformDefine.GUI_BLUR_KERNEL.uboName, kernel)
            pass.setUniform(ClientUniformDefine.DISTANCE_BLUR.uboName, blend)
            pass.draw(3, 1, 0, 0)
        }
    }

    override fun onDisabled() {
        blurTarget.close()
    }

}
