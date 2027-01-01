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
package net.ccbluex.liquidbounce.render

import com.google.common.base.Suppliers
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology
import com.mojang.renderpearl.api.pipeline.BindGroupLayout
import com.mojang.renderpearl.api.pipeline.BlendFunction
import com.mojang.renderpearl.api.pipeline.ColorTargetState
import com.mojang.renderpearl.api.pipeline.CompareOp
import com.mojang.renderpearl.api.pipeline.DepthStencilState
import com.mojang.blaze3d.pipeline.PipelineCache
import com.mojang.blaze3d.pipeline.RenderPipeline
import com.mojang.blaze3d.vertex.DefaultVertexFormat
import com.mojang.renderpearl.api.pipeline.UniformType
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap
import it.unimi.dsi.fastutil.objects.Reference2IntOpenHashMap
import net.ccbluex.liquidbounce.LiquidBounce
import net.ccbluex.liquidbounce.utils.kotlin.optional
import net.minecraft.client.gui.GuiPipeline
import net.minecraft.client.renderer.BindGroupLayouts
import net.minecraft.client.renderer.RenderPassLayouts
import net.minecraft.client.renderer.pipeline.RenderPipelines
import net.minecraft.resources.Identifier
import net.minecraft.util.Util

object ClientRenderPipelines {

    private val renderPipelines = Object2ObjectOpenHashMap<Identifier, RenderPipeline>()
    private val sortKeys = Reference2IntOpenHashMap<RenderPipeline>().apply { defaultReturnValue(Int.MAX_VALUE) }

    internal inline fun newPipeline(
        name: String,
        builderAction: RenderPipeline.Builder.() -> Unit,
    ): RenderPipeline {
        val id = LiquidBounce.identifier("pipeline/$name")
        return RenderPipeline.Builder()
            .withLocation(id)
            .apply(builderAction)
            .build().also { r ->
                renderPipelines.put(id, r)?.let { error("Duplicated render pipeline: $id") }
                sortKeys.put(r, sortKeys.size)
            }
    }

    @JvmStatic
    fun sortKey(pipeline: RenderPipeline): Int = sortKeys.getInt(pipeline)

    /**
     * Projection, transforms and fog uniforms, as bound by vanilla world render pipelines.
     *
     * @see net.minecraft.client.renderer.pipeline.RenderPipelines#lines
     */
    private val MatricesFogSnippet = RenderPipeline.builder(RenderPipelines.GLOBALS_SNIPPET)
        .withBindGroupLayout(BindGroupLayouts.PROJECTION)
        .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
        .withBindGroupLayout(BindGroupLayouts.FOG)
        .buildSnippet()

    /**
     * Untextured GUI quads.
     *
     * @see net.minecraft.client.renderer.pipeline.RenderPipelines#gui
     */
    private val GuiSnippet = RenderPipeline.builder(RenderPipelines.GLOBALS_SNIPPET)
        .withBindGroupLayout(BindGroupLayouts.PROJECTION)
        .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
        .withVertexShader("core/gui")
        .withFragmentShader("core/gui")
        .withColorTargetState(ColorTargetState(BlendFunction.TRANSLUCENT))
        .withVertexBinding(0, DefaultVertexFormat.POSITION_COLOR)
        .withPrimitiveTopology(PrimitiveTopology.QUADS)
        .buildSnippet()

    /**
     * Textured GUI quads.
     *
     * @see net.minecraft.client.renderer.pipeline.RenderPipelines#gui
     */
    private val GuiTexturedSnippet = RenderPipeline.builder(RenderPipelines.GLOBALS_SNIPPET)
        .withBindGroupLayout(BindGroupLayouts.PROJECTION)
        .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
        .withVertexShader("core/position_tex_color")
        .withFragmentShader("core/position_tex_color")
        .withBindGroupLayout(BindGroupLayouts.SAMPLER0)
        .withColorTargetState(ColorTargetState(BlendFunction.TRANSLUCENT))
        .withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR)
        .withPrimitiveTopology(PrimitiveTopology.QUADS)
        .buildSnippet()

    /**
     * Translucent debug primitives without depth writing.
     *
     * @see net.minecraft.client.renderer.pipeline.RenderPipelines#debugPrimitive
     */
    private val DebugFilledSnippet = RenderPipeline.builder(RenderPipelines.GLOBALS_SNIPPET)
        .withBindGroupLayout(BindGroupLayouts.PROJECTION)
        .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
        .withVertexShader("core/position_color")
        .withFragmentShader("core/position_color")
        .withColorTargetState(ColorTargetState(BlendFunction.TRANSLUCENT))
        .withVertexBinding(0, DefaultVertexFormat.POSITION_COLOR)
        .withPrimitiveTopology(PrimitiveTopology.QUADS)
        .withDepthStencilState(DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false))
        .withCull(false)
        .buildSnippet()

    /**
     * Lines with per-vertex width.
     *
     * @see net.minecraft.client.renderer.pipeline.RenderPipelines#lines
     */
    private val LinesSnippet = RenderPipeline.builder(MatricesFogSnippet)
        .withVertexShader("core/rendertype_lines")
        .withFragmentShader("core/rendertype_lines")
        .withCull(false)
        .withVertexBinding(0, DefaultVertexFormat.POSITION_COLOR_NORMAL_LINE_WIDTH)
        .withPrimitiveTopology(PrimitiveTopology.LINES)
        .withDepthStencilState(DepthStencilState.DEFAULT)
        .buildSnippet()

    private inline fun RenderPipeline.Builder.bgraPosTexColorQuads() {
        withSnippet(GuiTexturedSnippet)
        withFragmentShader(ClientShaders.Fragment.BgraPosTex)
    }

    inline fun RenderPipeline.Builder.withBindGroupLayout(block: BindGroupLayout.Builder.() -> Unit) =
        this.withBindGroupLayout(BindGroupLayout.builder().apply(block).build())

    inline fun BindGroupLayout.Builder.withSampler(name: String) =
        this.withUniform(name, UniformType.COMBINED_IMAGE_SAMPLER)

    inline fun BindGroupLayout.Builder.withUniformBuffer(define: ClientUniformDefine) = define.appendTo(this)

    inline fun RenderPipeline.Builder.withUniformBuffer(define: ClientUniformDefine) =
        withBindGroupLayout(define.bindGroupLayout)

    private inline fun RenderPipeline.Builder.forWorldRender(noDepthTest: Boolean = true) {
        withCull(false)
        withColorTargetState(ColorTargetState(BlendFunction.TRANSLUCENT))
        if (noDepthTest) withDepthStencilState(optional())
    }

    inline fun RenderPipeline.Builder.screenQuadSnippet() = apply {
        withVertexShader(ClientShaders.Vertex.ScreenQuad)
        withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
    }

    private fun RenderPipeline.Builder.posColorSnippet(mode: PrimitiveTopology) {
        withSnippet(DebugFilledSnippet)
        withVertexBinding(0, DefaultVertexFormat.POSITION_COLOR)
        withPrimitiveTopology(mode)
    }

    private inline fun RenderPipeline.Builder.relativePosSnippet(mode: PrimitiveTopology) {
        withVertexShader(ClientShaders.Vertex.PosRelativeToCamera)
        withFragmentShader(ClientShaders.Fragment.PosRelativeToCamera)
        withVertexBinding(0, DefaultVertexFormat.POSITION)
        withPrimitiveTopology(mode)
    }

    private inline fun RenderPipeline.Builder.relativePosColorSnippet(mode: PrimitiveTopology) {
        withVertexShader(ClientShaders.Vertex.PosColorRelativeToCamera)
        withFragmentShader("core/position_color")
        withVertexBinding(0, DefaultVertexFormat.POSITION_COLOR)
        withPrimitiveTopology(mode)
    }

    /**
     * Chromium on Windows blends text through Skia's mask gamma, sRGB with contrast 1 (`skia/BUILD.gn`).
     * On Linux Skia skips it for grayscale text, and macOS text comes out of CoreText's own smoothing.
     */
    private fun RenderPipeline.Builder.fontMaskSnippet() {
        withSnippet(GuiTexturedSnippet)
        withFragmentShader(ClientShaders.Fragment.FontMask)
        if (Util.getPlatform() == Util.OS.WINDOWS) {
            withShaderDefine("TEXT_CONTRAST", 1f)
        }
    }

    private fun RenderPipeline.gui() = GuiPipeline.of(Suppliers.ofInstance(this))

    // Browsers paint with premultiplied alpha
    object BROWSER {
        @JvmField
        val Texture = newPipeline("browser/texture") {
            withSnippet(GuiTexturedSnippet)
            withColorTargetState(ColorTargetState(BlendFunction.TRANSLUCENT_PREMULTIPLIED_ALPHA))
        }.gui()

        @JvmField
        val BgraTexture = newPipeline("browser/bgra_texture") {
            bgraPosTexColorQuads()
            withColorTargetState(ColorTargetState(BlendFunction.TRANSLUCENT_PREMULTIPLIED_ALPHA))
        }.gui()
    }

    object GUI {
        private fun RenderPipeline.Builder.guiPosColorSnippet(mode: PrimitiveTopology) {
            withSnippet(GuiSnippet)
            withVertexBinding(0, DefaultVertexFormat.POSITION_COLOR)
            withPrimitiveTopology(mode)
        }

        private val CircleLut = newPipeline("gui/circle_lut") {
            withSnippet(GuiSnippet)
            withVertexShader(ClientShaders.Vertex.GuiCircleLut)
            withFragmentShader(ClientShaders.Fragment.GuiCircleLut)
            withBindGroupLayout(BindGroupLayouts.SAMPLER0)
            withVertexBinding(0, ClientVertexFormats.GUI_CIRCLE_LUT)
            withPrimitiveTopology(PrimitiveTopology.QUADS)
        }.gui()

        private val RoundedRect = newPipeline("gui/rounded_rect") {
            withSnippet(GuiSnippet)
            withVertexShader(ClientShaders.Vertex.GuiRoundedRect)
            withFragmentShader(ClientShaders.Fragment.GuiRoundedRect)
            withVertexBinding(0, ClientVertexFormats.GUI_ROUNDED_RECT)
            withPrimitiveTopology(PrimitiveTopology.QUADS)
        }.gui()

        /**
         * Anti-aliased indicator arrow. [ClientVertexFormats.GUI_ROUNDED_RECT]'s slots carry its own parameters: UV0
         * the local position, UV1 the size, LineWidth the tail notch.
         */
        @JvmField
        val Arrow = newPipeline("gui/arrow") {
            withSnippet(GuiSnippet)
            withVertexShader(ClientShaders.Vertex.GuiArrow)
            withFragmentShader(ClientShaders.Fragment.GuiArrow)
            withVertexBinding(0, ClientVertexFormats.GUI_ROUNDED_RECT)
            withPrimitiveTopology(PrimitiveTopology.QUADS)
        }

        private val Lines = newPipeline("gui/lines") {
            guiPosColorSnippet(PrimitiveTopology.DEBUG_LINES)
        }.gui()

        private val Triangles = newPipeline("gui/triangles") {
            guiPosColorSnippet(PrimitiveTopology.TRIANGLES)
        }.gui()

        private val LinesNoCull = newPipeline("gui/lines_no_cull") {
            guiPosColorSnippet(PrimitiveTopology.DEBUG_LINES)
            withCull(false)
        }.gui()

        private val TrianglesNoCull = newPipeline("gui/triangles_no_cull") {
            guiPosColorSnippet(PrimitiveTopology.TRIANGLES)
            withCull(false)
        }.gui()

        @JvmField
        val SmoothTexture = newPipeline("gui/smooth_texture") {
            withSnippet(GuiTexturedSnippet)
            withColorTargetState(ColorTargetState(BlendFunction.TRANSLUCENT))
            withDepthStencilState(optional())
        }.gui()

        @JvmField
        val TexQuadNoCull = newPipeline("gui/tex_quad_no_cull") {
            withSnippet(GuiTexturedSnippet)
            withCull(false)
        }.gui()

        @JvmField
        val FontMask = newPipeline("gui/font_mask") {
            fontMaskSnippet()
        }.gui()

        @JvmStatic
        fun lines(cull: Boolean) = if (cull) Lines else LinesNoCull

        @JvmStatic
        fun triangles(cull: Boolean) = if (cull) Triangles else TrianglesNoCull

        @JvmStatic
        fun circleLut() = CircleLut

        @JvmStatic
        fun roundedRect() = RoundedRect
    }

    /**
     * @see RenderPipelines.LINES_TRANSLUCENT
     */
    @JvmField
    val LinesWithWidth = newPipeline("lines_with_width") {
        withSnippet(LinesSnippet)
        forWorldRender()
    }

    private val Lines = newPipeline("lines") {
        posColorSnippet(PrimitiveTopology.DEBUG_LINES)
        forWorldRender()
    }

    private val LinesDepthTested = newPipeline("lines_depth_tested") {
        posColorSnippet(PrimitiveTopology.DEBUG_LINES)
        forWorldRender(noDepthTest = false)
    }

    @JvmStatic
    fun lines(noDepthTest: Boolean) = if (noDepthTest) Lines else LinesDepthTested

    private val LinesRelativeToCamera = newPipeline("lines_relative_to_camera") {
        withSnippet(DebugFilledSnippet)
        relativePosColorSnippet(PrimitiveTopology.DEBUG_LINES)
        withUniformBuffer(ClientUniformDefine.MESH_BASE_BLOCK_POS)
        withUniformBuffer(ClientUniformDefine.DISTANCE_FADE)
        forWorldRender()
    }

    private val LinesRelativeToCameraNoColor = newPipeline("lines_relative_to_camera_no_color") {
        withSnippet(DebugFilledSnippet)
        relativePosSnippet(PrimitiveTopology.DEBUG_LINES)
        withUniformBuffer(ClientUniformDefine.MESH_BASE_BLOCK_POS)
        withUniformBuffer(ClientUniformDefine.DISTANCE_FADE)
        forWorldRender()
    }

    @JvmStatic
    fun relativeLines(useColor: Boolean) = if (useColor) LinesRelativeToCamera else LinesRelativeToCameraNoColor

    @JvmField
    val LineStrip = newPipeline("line_strip") {
        posColorSnippet(PrimitiveTopology.DEBUG_LINE_STRIP)
        forWorldRender()
    }

    private val Triangles = newPipeline("triangles") {
        posColorSnippet(PrimitiveTopology.TRIANGLES)
        forWorldRender()
    }

    private val TrianglesDepthTested = newPipeline("triangles_depth_tested") {
        posColorSnippet(PrimitiveTopology.TRIANGLES)
        forWorldRender(noDepthTest = false)
    }

    @JvmStatic
    fun triangles(noDepthTest: Boolean) = if (noDepthTest) Triangles else TrianglesDepthTested

    private val TriangleStrip = newPipeline("triangle_strip") {
        posColorSnippet(PrimitiveTopology.TRIANGLE_STRIP)
        forWorldRender(noDepthTest = false)
    }

    private val TriangleStripNoDepthTest = newPipeline("triangle_strip_no_depth_test") {
        posColorSnippet(PrimitiveTopology.TRIANGLE_STRIP)
        forWorldRender(noDepthTest = true)
    }

    @JvmStatic
    fun triangleStrip(noDepthTest: Boolean) = if (noDepthTest) TriangleStripNoDepthTest else TriangleStrip

    private val Quads = newPipeline("quads") {
        posColorSnippet(PrimitiveTopology.QUADS)
        forWorldRender()
    }

    private val QuadsDepthTested = newPipeline("quads_depth_tested") {
        posColorSnippet(PrimitiveTopology.QUADS)
        forWorldRender(noDepthTest = false)
    }

    @JvmStatic
    fun quads(noDepthTest: Boolean) = if (noDepthTest) Quads else QuadsDepthTested

    private val QuadsRelativeToCamera = newPipeline("quads_relative_to_camera") {
        withSnippet(DebugFilledSnippet)
        relativePosColorSnippet(PrimitiveTopology.QUADS)
        withUniformBuffer(ClientUniformDefine.MESH_BASE_BLOCK_POS)
        withUniformBuffer(ClientUniformDefine.DISTANCE_FADE)
        forWorldRender()
    }

    private val QuadsRelativeToCameraNoColor = newPipeline("quads_relative_to_camera_no_color") {
        withSnippet(DebugFilledSnippet)
        relativePosSnippet(PrimitiveTopology.QUADS)
        withUniformBuffer(ClientUniformDefine.MESH_BASE_BLOCK_POS)
        withUniformBuffer(ClientUniformDefine.DISTANCE_FADE)
        forWorldRender()
    }

    @JvmStatic
    fun relativeQuads(useColor: Boolean) = if (useColor) QuadsRelativeToCamera else QuadsRelativeToCameraNoColor

    /**
     * @see net.ccbluex.liquidbounce.features.module.modules.render.ModuleStorageESP
     * @see net.ccbluex.liquidbounce.features.module.modules.render.ModuleBlockESP
     */
    private val OutlineQuads = newPipeline("outline_quads") {
        withSnippet(DebugFilledSnippet)
        withVertexShader(ClientShaders.Vertex.PosColorRelativeToCamera)
        withVertexBinding(0, DefaultVertexFormat.POSITION_COLOR)
        withPrimitiveTopology(PrimitiveTopology.QUADS)
        withUniformBuffer(ClientUniformDefine.MESH_BASE_BLOCK_POS)
        withUniformBuffer(ClientUniformDefine.DISTANCE_FADE)
        forWorldRender()
    }

    private val OutlineQuadsNoColor = newPipeline("outline_quads_no_color") {
        withSnippet(DebugFilledSnippet)
        withVertexShader(ClientShaders.Vertex.PosRelativeToCamera)
        withFragmentShader(ClientShaders.Fragment.PosRelativeToCamera)
        withVertexBinding(0, DefaultVertexFormat.POSITION)
        withPrimitiveTopology(PrimitiveTopology.QUADS)
        withUniformBuffer(ClientUniformDefine.MESH_BASE_BLOCK_POS)
        withUniformBuffer(ClientUniformDefine.DISTANCE_FADE)
        forWorldRender()
    }

    @JvmStatic
    fun outlineQuads(useColor: Boolean) = if (useColor) OutlineQuads else OutlineQuadsNoColor

    private val TexQuads = newPipeline("tex_quads") {
        withSnippet(GuiTexturedSnippet)
        withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR)
        withPrimitiveTopology(PrimitiveTopology.QUADS)
        forWorldRender()
    }

    private val TexQuadsDepthTested = newPipeline("tex_quads_depth_tested") {
        withSnippet(GuiTexturedSnippet)
        withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR)
        withPrimitiveTopology(PrimitiveTopology.QUADS)
        forWorldRender(noDepthTest = false)
        withDepthStencilState(DepthStencilState.DEFAULT)
    }

    @JvmStatic
    fun texQuads(noDepthTest: Boolean) = if (noDepthTest) TexQuads else TexQuadsDepthTested

    @JvmField
    val FontMaskQuads = newPipeline("font_mask_quads") {
        fontMaskSnippet()
        withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR)
        withPrimitiveTopology(PrimitiveTopology.QUADS)
        forWorldRender()
    }

    private fun RenderPipeline.Builder.roundedRectSnippet() {
        withSnippet(DebugFilledSnippet)
        withVertexShader(ClientShaders.Vertex.Circle)
        withFragmentShader(ClientShaders.Fragment.RoundedRect)
        withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR)
        withPrimitiveTopology(PrimitiveTopology.QUADS)
        withUniformBuffer(ClientUniformDefine.ROUNDED_RECT)
    }

    private fun RenderPipeline.Builder.gradientCircleSnippet() {
        withSnippet(DebugFilledSnippet)
        withVertexShader(ClientShaders.Vertex.GradientCircle)
        withFragmentShader(ClientShaders.Fragment.GradientCircle)
        withVertexBinding(0, ClientVertexFormats.GRADIENT_CIRCLE)
        withPrimitiveTopology(PrimitiveTopology.QUADS)
    }

    private val RoundedRect = newPipeline("rounded_rect") {
        roundedRectSnippet()
        forWorldRender(noDepthTest = false)
    }

    private val RoundedRectNoDepthTest = newPipeline("rounded_rect_no_depth_test") {
        roundedRectSnippet()
        forWorldRender(noDepthTest = true)
    }

    fun roundedRect(noDepthTest: Boolean) = if (noDepthTest) RoundedRectNoDepthTest else RoundedRect

    private val GradientCircle = newPipeline("gradient_circle") {
        gradientCircleSnippet()
        forWorldRender(noDepthTest = false)
    }

    private val GradientCircleNoDepthTest = newPipeline("gradient_circle_no_depth_test") {
        gradientCircleSnippet()
        forWorldRender(noDepthTest = true)
    }

    fun gradientCircle(noDepthTest: Boolean) =
        if (noDepthTest) GradientCircleNoDepthTest else GradientCircle

    private fun RenderPipeline.Builder.heartSdfSnippet() {
        withSnippet(DebugFilledSnippet)
        withVertexShader(ClientShaders.Vertex.Circle)
        withFragmentShader(ClientShaders.Fragment.HeartSDF)
        withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR)
        withPrimitiveTopology(PrimitiveTopology.QUADS)
    }

    private val Heart = newPipeline("heart") {
        heartSdfSnippet()
        forWorldRender(noDepthTest = false)
    }

    private val HeartNoDepthTest = newPipeline("heart_no_depth_test") {
        heartSdfSnippet()
        forWorldRender(noDepthTest = true)
    }

    fun heart(noDepthTest: Boolean) = if (noDepthTest) HeartNoDepthTest else Heart

    @JvmField
    val Torus = newPipeline("torus") {
        withSnippet(DebugFilledSnippet)
        withVertexShader(ClientShaders.Vertex.Torus)
        withFragmentShader(ClientShaders.Fragment.Torus)
        withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL)
        withBindGroupLayout {
            withSampler("Scene")
        }
        withDepthStencilState(DepthStencilState.DEFAULT)
        withCull(true)
    }

    // Special

    @JvmField
    val ChamsImage = newPipeline("chams/image_blit") {
        screenQuadSnippet()
        withFragmentShader(ClientShaders.Fragment.Chams)
        withBindGroupLayout {
            withSampler("entityColor")
            withSampler("entityDepth")
            withSampler("sceneDepth")
            withSampler("image")
        }
        withUniformBuffer(ClientUniformDefine.CHAMS)
        withColorTargetState(ColorTargetState(BlendFunction.TRANSLUCENT))
        withDepthStencilState(optional())
    }

    val ChamsVisible = newPipeline("chams/visible_blit") {
        screenQuadSnippet()
        withFragmentShader(ClientShaders.Fragment.ChamsSplit)
        withBindGroupLayout {
            withSampler("entityColor")
            withSampler("entityDepth")
            withSampler("sceneDepth")
        }
        withColorTargetState(ColorTargetState(BlendFunction.TRANSLUCENT))
        withDepthStencilState(optional())
    }

    val ChamsHidden = newPipeline("chams/hidden_silhouette") {
        screenQuadSnippet()
        withFragmentShader(ClientShaders.Fragment.ChamsSplit)
        withShaderDefine("HIDDEN", 1)
        withBindGroupLayout {
            withSampler("entityColor")
            withSampler("entityDepth")
            withSampler("sceneDepth")
        }
        withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
        withColorTargetState(ColorTargetState(BlendFunction.TRANSLUCENT))
        withDepthStencilState(optional())
    }

    @JvmField
    val ItemChams = newPipeline("item_chams") {
        screenQuadSnippet()
        withFragmentShader(ClientShaders.Fragment.Glow)
        withBindGroupLayout {
            withSampler("texture0")
            withSampler("image")
            withUniformBuffer(ClientUniformDefine.HAND_ITEM_LIGHTMAP)
        }
        withColorTargetState(ColorTargetState.DEFAULT)
        withDepthStencilState(optional())
    }

    /**
     * Additive effect layer (flow, trail, glow, chromatic, scanlines) drawn over the held item.
     */
    @JvmField
    val ItemChamsEffects = newPipeline("item_chams/effects") {
        screenQuadSnippet()
        withFragmentShader(ClientShaders.Fragment.ItemChamsEffects)
        withBindGroupLayout {
            withSampler("capture")
            withSampler("depthTex")
            withSampler("trail")
            withUniformBuffer(ClientUniformDefine.ITEM_CHAMS_EFFECTS)
        }
        withColorTargetState(ColorTargetState(BlendFunction.ADDITIVE))
        withDepthStencilState(optional())
    }

    /**
     * Recovers the held item from the capture with an animated hue/brightness shift.
     */
    @JvmField
    val ItemChamsRecolor = newPipeline("item_chams/recolor") {
        screenQuadSnippet()
        withFragmentShader(ClientShaders.Fragment.ItemChamsRecolor)
        withBindGroupLayout {
            withSampler("capture")
            withSampler("depthTex")
            withUniformBuffer(ClientUniformDefine.ITEM_CHAMS_EFFECTS)
        }
        withColorTargetState(ColorTargetState(BlendFunction.TRANSLUCENT))
        withDepthStencilState(optional())
    }

    /**
     * Accumulates the captured held item into the trail history buffer with decay.
     */
    @JvmField
    val ItemChamsTrail = newPipeline("item_chams/trail") {
        screenQuadSnippet()
        withFragmentShader(ClientShaders.Fragment.ItemChamsTrail)
        withBindGroupLayout {
            withSampler("capture")
            withSampler("depthTex")
            withSampler("history")
            withUniformBuffer(ClientUniformDefine.ITEM_CHAMS_EFFECTS)
        }
        withColorTargetState(ColorTargetState.DEFAULT)
        withDepthStencilState(optional())
    }

    @JvmField
    val ChamsBlit: RenderPipeline = newPipeline("chams/blit") {
        withSnippet(RenderPipelines.GLOBALS_SNIPPET)
        screenQuadSnippet()
        withFragmentShader("core/blit_screen")
        withBindGroupLayout(BindGroupLayouts.IN_SAMPLER)
        withColorTargetState(ColorTargetState(BlendFunction.TRANSLUCENT))
        withDepthStencilState(optional())
    }

    @JvmField
    val GuiBlurH = newPipeline("blur_h") {
        screenQuadSnippet()
        withFragmentShader(ClientShaders.Fragment.GuiBlurH)
        withBindGroupLayout {
            withSampler("texture0")
            withUniformBuffer(ClientUniformDefine.GUI_BLUR_KERNEL)
        }
        withCull(false)
        withColorTargetState(ColorTargetState.DEFAULT)
        withDepthStencilState(optional())
    }

    @JvmField
    val GuiBlurV = newPipeline("blur_v") {
        screenQuadSnippet()
        withFragmentShader(ClientShaders.Fragment.GuiBlurV)
        withBindGroupLayout {
            withSampler("texture0")
            withSampler("overlay")
            withUniformBuffer(ClientUniformDefine.GUI_BLUR)
            withUniformBuffer(ClientUniformDefine.GUI_BLUR_KERNEL)
        }
        withCull(false)
        withColorTargetState(ColorTargetState(BlendFunction.TRANSLUCENT))
        withDepthStencilState(optional())
    }

    @JvmField
    val DistanceBlur = newPipeline("distance_blur") {
        screenQuadSnippet()
        withFragmentShader(ClientShaders.Fragment.DistanceBlur)
        withBindGroupLayout {
            withSampler("texture0")
            withSampler("sceneDepth")
            withUniformBuffer(ClientUniformDefine.GUI_BLUR_KERNEL)
            withUniformBuffer(ClientUniformDefine.DISTANCE_BLUR)
        }
        withCull(false)
        withColorTargetState(ColorTargetState(BlendFunction.TRANSLUCENT))
        withDepthStencilState(optional())
    }

    /**
     * @see RenderPipelines.ENTITY_OUTLINE_BLIT
     */
    @JvmField
    val GuiBlurBlit = newPipeline("blur_blit") {
        withSnippet(RenderPipelines.GLOBALS_SNIPPET)
        screenQuadSnippet()
        withFragmentShader("core/blit_screen")
        withBindGroupLayout(BindGroupLayouts.IN_SAMPLER)
        withColorTargetState(
            ColorTargetState(
                optional(BlendFunction.TRANSLUCENT_PREMULTIPLIED_ALPHA),
                ColorTargetState.WRITE_COLOR,
            )
        )
        withDepthStencilState(optional())
    }

    @JvmField
    val Blend = newPipeline("blend") {
        withVertexShader(ClientShaders.Vertex.PlainPosTex)
        withFragmentShader(ClientShaders.Fragment.Blend)
        withVertexBinding(0, DefaultVertexFormat.POSITION_TEX)
        withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
        withBindGroupLayout {
            withSampler("texture0")
        }
        withUniformBuffer(ClientUniformDefine.BLEND)
        withColorTargetState(ColorTargetState.DEFAULT)
    }

    val ColorGrading = colorGrading("color_grading", hand = false)

    val ColorGradingHand = colorGrading("color_grading/hand", hand = true)

    private fun colorGrading(name: String, hand: Boolean) = newPipeline(name) {
        screenQuadSnippet()
        withFragmentShader(ClientShaders.Fragment.ColorGrading)
        if (hand) {
            withShaderDefine("HAND")
        }
        withBindGroupLayout {
            withSampler("InSampler")
            if (hand) {
                withSampler("DepthSampler")
            }
            withUniformBuffer(ClientUniformDefine.COLOR_GRADING)
        }
        withCull(false)
        withColorTargetState(ColorTargetState.DEFAULT)
        withDepthStencilState(optional())
    }

    @JvmStatic
    fun pipelinesToPrecompile(): List<PipelineCache.Key> {
        BROWSER
        GUI

        return renderPipelines.values.flatMap { pipeline ->
            val layouts = if (pipeline.wantsDepthTexture()) {
                listOf(RenderPassLayouts.COLOR_DEPTH)
            } else {
                listOf(RenderPassLayouts.COLOR_ONLY, RenderPassLayouts.COLOR_DEPTH)
            }
            layouts.map { PipelineCache.Key(pipeline, it.subpass(0)) }
        }
    }

}
