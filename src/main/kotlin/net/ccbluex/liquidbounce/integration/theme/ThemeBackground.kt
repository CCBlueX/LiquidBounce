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
package net.ccbluex.liquidbounce.integration.theme

import com.mojang.renderpearl.api.GpuFormat
import com.mojang.renderpearl.api.pipeline.ColorTargetState
import com.mojang.blaze3d.pipeline.PipelineBuilder
import com.mojang.blaze3d.pipeline.RenderPipeline
import com.mojang.blaze3d.pipeline.ShaderSource
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline
import com.mojang.blaze3d.platform.NativeImage
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.renderpearl.api.textures.FilterMode
import com.mojang.renderpearl.api.textures.GpuTexture
import com.mojang.renderpearl.api.textures.GpuTextureView
import net.ccbluex.liquidbounce.LiquidBounce
import net.ccbluex.liquidbounce.render.ClientRenderPipelines.screenQuadSnippet
import net.ccbluex.liquidbounce.render.ClientRenderPipelines.withUniformBuffer
import net.ccbluex.liquidbounce.render.ClientUniformDefine
import net.ccbluex.liquidbounce.render.createRenderPass
import net.ccbluex.liquidbounce.render.drawBlitOnCurrentLayer
import net.ccbluex.liquidbounce.render.drawTexQuad
import net.ccbluex.liquidbounce.render.utils.LiteralShaderSource
import net.ccbluex.liquidbounce.utils.client.clientStartDurationMs
import net.ccbluex.liquidbounce.utils.client.gpuDevice
import net.ccbluex.liquidbounce.utils.client.mc
import net.ccbluex.liquidbounce.utils.kotlin.SimpleReloadListener
import net.ccbluex.liquidbounce.utils.kotlin.optional
import net.ccbluex.liquidbounce.utils.render.asTexture
import net.ccbluex.liquidbounce.utils.render.asTextureSetup
import net.ccbluex.liquidbounce.utils.render.asView
import net.ccbluex.liquidbounce.utils.render.textureSetup
import net.ccbluex.liquidbounce.utils.render.writeStd140
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.render.TextureSetup
import net.minecraft.client.renderer.RenderPassLayouts
import java.util.Locale
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executor

sealed interface ThemeBackground : AutoCloseable, SimpleReloadListener {

    /**
     * Returns false to let Minecraft render its default wallpaper.
     */
    object None : ThemeBackground {
        override fun draw(
            context: GuiGraphicsExtractor,
            width: Int,
            height: Int,
            mouseX: Int,
            mouseY: Int,
            delta: Float
        ): Boolean = false // Show default Minecraft wallpaper

        override fun close() = Unit
    }

    /**
     * Background implementation that renders a static image texture.
     */
    class Image(
        private val metadata: ThemeMetadata,
        image: NativeImage,
    ) : ThemeBackground {

        private val texture = image.asTexture { "ThemeBackground/Image - ${metadata.name}" }
        private val textureSetup = texture.textureSetup

        override fun draw(
            context: GuiGraphicsExtractor,
            width: Int,
            height: Int,
            mouseX: Int,
            mouseY: Int,
            delta: Float
        ): Boolean {
            context.drawTexQuad(
                textureSetup,
                x0 = 0f, y0 = 0f,
                x1 = width.toFloat(), y1 = height.toFloat(),
            )

            return true
        }

        override fun close() {
            texture.close()
        }
    }

    /**
     * Background implementation that renders using a custom shader.
     * @param pipeline the shader render pipeline
     */
    class Shader private constructor(
        private val metadata: ThemeMetadata,
        private val pipeline: RenderPipeline,
        private val shaderSource: ShaderSource,
    ) : ThemeBackground {

        private var compileGeneration = 0
        @Volatile
        private var compiledPipeline: CompiledRenderPipeline? = null

        private val ubo = ClientUniformDefine.THEME_BACKGROUND.createRingBuffer {
            "ThemeShaderBackground UBO - ${metadata.name}"
        }

        private var background: GpuTexture? = null
        private var backgroundView: GpuTextureView? = null
        private var textureSetup: TextureSetup? = null

        override fun draw(
            context: GuiGraphicsExtractor,
            width: Int,
            height: Int,
            mouseX: Int,
            mouseY: Int,
            delta: Float
        ): Boolean {
            val prepared = compiledPipeline ?: return false

            val framebufferWidth = mc.window.width
            val framebufferHeight = mc.window.height

            ubo.rotate()
            val uboSlice = ubo.currentBuffer().slice()
            uboSlice.writeStd140 {
                putFloat(clientStartDurationMs / 1000F)
                putVec2(mouseX.toFloat(), mouseY.toFloat())
                putVec2(framebufferWidth.toFloat(), framebufferHeight.toFloat())
            }

            resizeIfNeeded(framebufferWidth, framebufferHeight)

            backgroundView!!.createRenderPass(
                { "ThemeShaderBackground Pass - ${metadata.name}" }
            ).use { pass ->
                pass.setPipeline(prepared)
                pass.setUniform(ClientUniformDefine.THEME_BACKGROUND.uboName, uboSlice)
                pass.draw(3, 1, 0, 0)
            }

            context.drawBlitOnCurrentLayer(
                textureSetup!!,
                x0 = 0, y0 = 0,
                x1 = width, y1 = height,
                u1 = 0f, v1 = 1f,
                u2 = 1f, v2 = 0f,
            )

            return true
        }

        override fun close() {
            ubo.close()
            compiledPipeline?.close()
            compiledPipeline = null
            backgroundView?.close()
            background?.close()
        }

        override fun reload(taskExecutor: Executor, reloadExecutor: Executor): CompletableFuture<Void> {
            val generation = ++compileGeneration
            compiledPipeline?.close()
            compiledPipeline = null
            val builder = PipelineBuilder(gpuDevice)
            return builder.compilePipeline(
                pipeline,
                RenderPassLayouts.COLOR_ONLY.subpass(0),
                shaderSource,
                taskExecutor,
            ).thenApplyAsync({ pending -> pending.finishCompile() }, reloadExecutor)
                .thenAcceptAsync({ compiled ->
                    if (compiled == null) {
                        return@thenAcceptAsync
                    }
                    if (generation != compileGeneration) {
                        compiled.close()
                        return@thenAcceptAsync
                    }
                    compiledPipeline = compiled
                }, reloadExecutor)
                .whenComplete { _, _ -> builder.close() }
        }

        private fun resizeIfNeeded(
            framebufferWidth: Int,
            framebufferHeight: Int,
        ) {
            if (background == null ||
                background!!.getWidth(0) != framebufferWidth ||
                background!!.getHeight(0) != framebufferHeight
            ) {
                background?.close()
                background = gpuDevice.createTexture(
                    "ThemeBackground/Shader - ${metadata.name} ($framebufferWidth x $framebufferHeight)",
                    GpuTexture.USAGE_RENDER_ATTACHMENT or GpuTexture.USAGE_TEXTURE_BINDING,
                    GpuFormat.RGBA8_UNORM, framebufferWidth, framebufferHeight,
                    1, 1,
                )
                backgroundView?.close()
                backgroundView = background!!.asView()
                textureSetup = backgroundView!!.asTextureSetup(sampler)
            }
        }

        companion {

            private val sampler = RenderSystem.getSamplerCache().getRepeat(FilterMode.NEAREST)

            fun build(
                metadata: ThemeMetadata,
                background: Background,
                fragmentShader: String,
            ): Shader {
                val bgName = background.name.lowercase(Locale.US)
                val themeName = metadata.name.lowercase(Locale.US)

                val fshId = LiquidBounce.identifier("shader/fsh/theme-bg-$themeName-$bgName")

                val pipeline = RenderPipeline.builder()
                    .withLocation(LiquidBounce.identifier("pipeline/theme-bg-$themeName"))
                    .screenQuadSnippet()
                    .withFragmentShader(fshId)
                    .withUniformBuffer(ClientUniformDefine.THEME_BACKGROUND)
                    .withColorTargetState(ColorTargetState.DEFAULT)
                    .withDepthStencilState(optional())
                    .build()

                return Shader(metadata, pipeline, LiteralShaderSource(mapOf(fshId to fragmentShader)))
            }
        }
    }

    /**
     * Draws the background on the screen.
     * @param context The drawing context
     * @param width Screen width
     * @param height Screen height
     * @param mouseX Mouse X coordinate
     * @param mouseY Mouse Y coordinate
     * @param delta Time delta for animations
     * @return true if background was drawn, false to use default Minecraft background
     */
    @Suppress("LongParameterList")
    fun draw(
        context: GuiGraphicsExtractor,
        width: Int,
        height: Int,
        mouseX: Int,
        mouseY: Int,
        delta: Float
    ): Boolean

    /**
     * Called when resources are reloaded.
     */
    override fun reload(taskExecutor: Executor, reloadExecutor: Executor): CompletableFuture<Void> =
        CompletableFuture.completedFuture(null)
}
