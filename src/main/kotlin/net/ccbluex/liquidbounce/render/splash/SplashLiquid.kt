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
import net.ccbluex.liquidbounce.utils.render.writeStd140
import net.ccbluex.liquidbounce.utils.render.asView
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.render.TextureSetup
import net.minecraft.util.ARGB
import net.minecraft.util.Util
import java.util.concurrent.CompletableFuture

/**
 * Paints the animated liquid behind the splash across the whole screen.
 *
 * A shader renders the liquid into a small offscreen texture, which a GUI quad then stretches over the
 * screen. The splash animation is drawn on top of it afterwards.
 */
class SplashLiquid(
    private val background: Int,
    private val accent: Int,
) : AutoCloseable {

    private val uniform = ClientUniformDefine.SPLASH_LIQUID.createSingleBuffer()

    private val compiledPipeline: CompletableFuture<CompiledRenderPipeline?> = compilePipeline()

    private val texture = gpuDevice.createTexture(
        { "${LiquidBounce.CLIENT_NAME} Splash Liquid" },
        GpuTexture.USAGE_TEXTURE_BINDING or GpuTexture.USAGE_RENDER_ATTACHMENT,
        GpuFormat.RGBA8_UNORM,
        WIDTH,
        HEIGHT,
        1,
        1,
    )
    private val view = texture.asView()
    private val textureSetup = TextureSetup.singleTexture(
        view,
        RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR),
    )
    private var time = 0f

    /**
     * Draws the liquid over the whole screen; [millis] advances the animation and [alpha] fades it out.
     */
    fun draw(graphics: GuiGraphicsExtractor, millis: Float, alpha: Float) {
        val pipeline = compiledPipeline.getNow(null) ?: return
        time += millis * 0.001f
        renderLiquid(pipeline)
        graphics.drawTexQuad(
            textureSetup,
            x0 = 0f,
            y0 = 0f,
            x1 = graphics.guiWidth().toFloat(),
            y1 = graphics.guiHeight().toFloat(),
            argb = ARGB.white(alpha.coerceIn(0f, 1f)),
        )
    }

    private fun renderLiquid(pipeline: CompiledRenderPipeline) {
        val window = mc.window
        uniform.writeStd140 {
            putFloat(time)
            putFloat(window.width.toFloat() / window.height.coerceAtLeast(1))
            putVec4(ARGB.red(accent) / 255f, ARGB.green(accent) / 255f, ARGB.blue(accent) / 255f, 1f)
            putVec4(
                ARGB.red(background) / 255f,
                ARGB.green(background) / 255f,
                ARGB.blue(background) / 255f,
                1f,
            )
        }
        view.createRenderPass({ "${LiquidBounce.CLIENT_NAME} Splash Liquid" }).use { pass ->
            pass.setPipeline(pipeline)
            pass.setUniform(ClientUniformDefine.SPLASH_LIQUID.uboName, uniform)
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
        val shaderId = ClientShaders.Fragment.SplashLiquid
        val pipeline = RenderPipeline.Builder()
            .withLocation(LiquidBounce.identifier("pipeline/splash-liquid-early"))
            .screenQuadSnippet()
            .withFragmentShader(shaderId)
            .withUniformBuffer(ClientUniformDefine.SPLASH_LIQUID)
            .withColorTargetState(ColorTargetState.DEFAULT)
            .withDepthStencilState(optional())
            .build()
        val source = LiteralShaderSource(
            mapOf(shaderId to LiquidBounce.resourceToString("shaders/splash/liquid.frag"))
        )
        return gpuDevice.compilePipeline(pipeline, source, Util.backgroundExecutor())
            .thenApplyAsync({ it.finishCompile() }, mc)
    }

    private companion object {
        const val WIDTH = 320
        const val HEIGHT = 180
    }

}
