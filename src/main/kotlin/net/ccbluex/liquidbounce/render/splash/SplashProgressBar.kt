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
package net.ccbluex.liquidbounce.render.splash

import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.renderpearl.api.GpuFormat
import com.mojang.renderpearl.api.pipeline.ColorTargetState
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline
import com.mojang.renderpearl.api.pipeline.RenderPipeline
import com.mojang.renderpearl.api.textures.FilterMode
import com.mojang.renderpearl.api.textures.GpuTexture
import net.ccbluex.liquidbounce.LiquidBounce
import net.ccbluex.liquidbounce.render.ClientRenderPipelines.screenQuadSnippet
import net.ccbluex.liquidbounce.render.ClientRenderPipelines.withUniformBuffer
import net.ccbluex.liquidbounce.render.ClientShaders
import net.ccbluex.liquidbounce.render.ClientUniformDefine
import net.ccbluex.liquidbounce.render.createRenderPass
import net.ccbluex.liquidbounce.render.drawTexQuad
import net.ccbluex.liquidbounce.render.utils.LiteralShaderSource
import net.ccbluex.liquidbounce.utils.client.gpuDevice
import net.ccbluex.liquidbounce.utils.client.mc
import net.ccbluex.liquidbounce.utils.kotlin.optional
import net.ccbluex.liquidbounce.utils.render.asView
import net.ccbluex.liquidbounce.utils.render.writeStd140
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.render.TextureSetup
import net.minecraft.util.ARGB
import net.minecraft.util.Util
import java.util.concurrent.CompletableFuture

class SplashProgressBar(
    animationWidth: Float,
    animationHeight: Float,
    private val accent: Int,
) : AutoCloseable {

    private val barWidth = animationWidth * 0.34f
    private val barHeight = maxOf(4f, animationWidth * 0.0045f)
    private val barLeft = (animationWidth - barWidth) * 0.5f
    private val barCenterY = animationHeight * 0.67875f
    private val margin = barHeight * 8f
    private val regionLeft = barLeft - margin
    private val regionTop = barCenterY - barHeight * 0.5f - margin
    private val regionWidth = barWidth + margin * 2f
    private val regionHeight = barHeight + margin * 2f

    private val uniform = ClientUniformDefine.SPLASH_PROGRESS.createSingleBuffer()

    private val compiledPipeline: CompletableFuture<CompiledRenderPipeline?> = compilePipeline()

    private val texture = gpuDevice.createTexture(
        { "${LiquidBounce.CLIENT_NAME} Splash Progress" },
        GpuTexture.USAGE_TEXTURE_BINDING or GpuTexture.USAGE_RENDER_ATTACHMENT,
        GpuFormat.RGBA8_UNORM,
        768,
        144,
        1,
        1,
    )
    private val view = texture.asView()
    private val textureSetup = TextureSetup.singleTexture(
        view,
        RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR),
    )

    fun draw(graphics: GuiGraphicsExtractor, progress: Float, elapsed: Float, alpha: Float) {
        if (elapsed < 0.5f || alpha <= 0f) {
            return
        }
        val pipeline = compiledPipeline.getNow(null) ?: return
        render(pipeline, progress, elapsed)
        graphics.drawTexQuad(
            textureSetup,
            x0 = regionLeft,
            y0 = regionTop,
            x1 = regionLeft + regionWidth,
            y1 = regionTop + regionHeight,
            argb = ARGB.white(alpha.coerceIn(0f, 1f)),
        )
    }

    private fun render(pipeline: CompiledRenderPipeline, progress: Float, elapsed: Float) {
        uniform.writeStd140 {
            putVec4(regionLeft, regionTop, regionWidth, regionHeight)
            putVec4(barLeft, barCenterY, barWidth, barHeight)
            putVec4(ARGB.red(accent) / 255f, ARGB.green(accent) / 255f, ARGB.blue(accent) / 255f, 1f)
            putVec4(elapsed, progress, 0f, 0f)
        }
        view.createRenderPass({ "${LiquidBounce.CLIENT_NAME} Splash Progress" }).use { pass ->
            pass.setPipeline(pipeline)
            pass.setUniform(ClientUniformDefine.SPLASH_PROGRESS.uboName, uniform)
            pass.draw(3, 1, 0, 0)
        }
    }

    override fun close() {
        if (!compiledPipeline.cancel(false)) {
            compiledPipeline.thenAccept { it?.close() }
        }
        uniform.buffer().close()
        view.close()
        texture.close()
    }

    private fun compilePipeline(): CompletableFuture<CompiledRenderPipeline?> {
        val shaderId = ClientShaders.Fragment.SplashProgress
        val pipeline = RenderPipeline.Builder()
            .withLocation(LiquidBounce.identifier("pipeline/splash-progress-early"))
            .screenQuadSnippet()
            .withFragmentShader(shaderId)
            .withUniformBuffer(ClientUniformDefine.SPLASH_PROGRESS)
            .withColorTargetState(ColorTargetState.DEFAULT)
            .withDepthStencilState(optional())
            .build()
        val source = LiteralShaderSource(
            mapOf(shaderId to LiquidBounce.resourceToString("shaders/splash/progress.frag"))
        )
        return gpuDevice.compilePipeline(pipeline, source, Util.backgroundExecutor())
            .thenApplyAsync({ it.finishCompile() }, mc)
    }

}
