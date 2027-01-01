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

import com.mojang.renderpearl.api.pipeline.IndexType
import com.mojang.renderpearl.api.GpuFormat
import com.mojang.renderpearl.api.buffers.GpuBufferSlice
import com.mojang.blaze3d.pipeline.RenderTarget
import com.mojang.renderpearl.api.commands.RenderPass
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.pipeline.RenderPipeline
import com.mojang.renderpearl.api.pipeline.RenderPassLayout
import com.mojang.renderpearl.api.textures.GpuTextureView
import net.ccbluex.liquidbounce.LiquidBounce
import net.ccbluex.liquidbounce.render.engine.type.Color4b
import net.ccbluex.liquidbounce.utils.client.gpuDevice
import net.minecraft.client.renderer.texture.TextureHandle
import org.joml.Matrix4f
import org.joml.Vector3f
import org.joml.Vector4f
import org.joml.Vector4fc
import java.util.Optional
import java.util.OptionalDouble
import java.util.function.Supplier

inline fun RenderPass.setPipeline(pipeline: RenderPipeline, subpass: RenderPassLayout.Subpass = activeSubpass()) {
    setPipeline(RenderSystem.getCompiledPipeline(pipeline, subpass))
}

@JvmName("setTextureUniforms")
inline fun RenderPass.setUniforms(textures: Map<String, TextureHandle?>) =
    textures.forEach { setUniform(it.key, it.value) }

@JvmName("setTextureUniform")
inline fun RenderPass.setUniform(name: String, texture: TextureHandle?) =
    setUniform(name, texture?.textureView(), texture?.sampler())

@JvmName("unsetTextureUniform")
inline fun RenderPass.unsetUniform(name: String) =
    setUniform(name, null, null)

@JvmName("setBufferUniforms")
inline fun RenderPass.setUniforms(uniforms: Map<String, GpuBufferSlice>) =
    uniforms.forEach { setUniform(it.key, it.value) }

inline fun RenderPass.bindDefaultUniforms() = RenderSystem.bindDefaultUniforms(this)

inline fun RenderPass.bindProjectionUniform() {
    RenderSystem.getProjectionMatrixBuffer()?.let { setUniform("Projection", it) }
}

inline fun RenderPass.bindFogUniform() {
    RenderSystem.getShaderFog()?.let { setUniform("Fog", it) }
}

inline fun RenderPass.bindGlobalsUniform() {
    RenderSystem.getGlobalSettingsUniform()?.let { setUniform("Globals", it) }
}

inline fun RenderPass.bindLightingUniform() {
    RenderSystem.getShaderLights()?.let { setUniform("Lighting", it) }
}

inline fun RenderPass.bindDynamicTransformsUniform(gpuBufferSlice: GpuBufferSlice) {
    setUniform("DynamicTransforms", gpuBufferSlice)
}

/**
 * Set vertex and index buffers for [RenderPass] and call [RenderPass.drawIndexed].
 *
 * This function assumes the [GpuBufferSlice]s are correctly aligned with corresponding vertex/index byte count.
 */
fun RenderPass.bindAndDraw(
    vertexSlice: GpuBufferSlice,
    indexSlice: GpuBufferSlice,
    indexType: IndexType,
    indexCount: Int,
) {
    setVertexBuffer(0, vertexSlice)
    setIndexBuffer(indexSlice.buffer, indexType)
    drawIndexed(
        indexCount,
        1,
        (indexSlice.offset / indexType.bytes).toInt(),
        0,
        0,
    )
}

private val COLOR_MODULATOR = Vector4f(1f)
private val VECTOR3F_0 = Vector3f()
private val TEXTURE_MATRIX = Matrix4f()

@JvmOverloads
fun getDynamicTransformsUniform(
    modelView: Matrix4f? = null,
    colorModulator: Color4b = Color4b.WHITE,
    modelOffset: Vector3f? = null,
): GpuBufferSlice {
    val slice = RenderSystem.getDynamicUniforms()
        .writeTransform(
            modelView ?: RenderSystem.getModelViewMatrixCopy(),
            colorModulator.toVector4f(COLOR_MODULATOR),
            modelOffset ?: VECTOR3F_0,
            TEXTURE_MATRIX,
        )

    return slice
}

private val RENDER_PASS_DEFAULT_LABEL = Supplier { LiquidBounce.CLIENT_NAME + " RenderPass" }

@JvmOverloads
fun RenderTarget.createRenderPass(
    labelGetter: Supplier<String> = RENDER_PASS_DEFAULT_LABEL,
    clearColor: Optional<Vector4fc> = Optional.empty(),
    clearDepth: OptionalDouble = OptionalDouble.empty(),
    useDepthAttachment: Boolean = true,
    renderArea: RenderPass.RenderArea = RenderPass.RenderArea(this.colorTextureView!!),
): RenderPass = newRenderPass(
    labelGetter,
    colorAttachment = this.colorTextureView!!,
    clearColor,
    depthAttachment = depthTextureView.takeIf { this.hasDepth() && useDepthAttachment },
    clearDepth,
    renderArea,
)

/**
 * RenderPass drawing into this view, color-only without [depthAttachment].
 */
@JvmOverloads
fun GpuTextureView.createRenderPass(
    labelGetter: Supplier<String> = RENDER_PASS_DEFAULT_LABEL,
    clearColor: Optional<Vector4fc> = Optional.empty(),
    depthAttachment: GpuTextureView? = null,
    renderArea: RenderPass.RenderArea = RenderPass.RenderArea(this),
): RenderPass = newRenderPass(
    labelGetter,
    colorAttachment = this,
    clearColor,
    depthAttachment,
    renderArea = renderArea,
)

/** This should only be accessed from render thread */
private val RENDER_PASS_LAYOUTS = HashMap<Pair<GpuFormat, GpuFormat?>, RenderPassLayout>()

/**
 * Derives the layout from the attachments of the pass.
 *
 * Every attachment format has to match the layout declaration, otherwise
 * [com.mojang.renderpearl.api.commands.RenderPassDescriptor.Builder] rejects the pass.
 */
private fun renderPassLayout(colorAttachment: GpuTextureView, depthAttachment: GpuTextureView?): RenderPassLayout {
    val colorFormat = colorAttachment.texture().format
    val depthFormat = depthAttachment?.texture()?.format

    return RENDER_PASS_LAYOUTS.computeIfAbsent(colorFormat to depthFormat) { (color, depth) ->
        if (depth == null) {
            RenderPassLayout.simple("LiquidBounce Color Only", color)
        } else {
            RenderPassLayout.simple("LiquidBounce Color + Depth", color, depth)
        }
    }
}

@Suppress("NOTHING_TO_INLINE")
private inline fun newRenderPass(
    labelGetter: Supplier<String> = RENDER_PASS_DEFAULT_LABEL,
    colorAttachment: GpuTextureView,
    clearColor: Optional<Vector4fc> = Optional.empty(),
    depthAttachment: GpuTextureView? = null,
    clearDepth: OptionalDouble = OptionalDouble.empty(),
    renderArea: RenderPass.RenderArea = RenderPass.RenderArea(colorAttachment),
): RenderPass = gpuDevice.createCommandEncoder().createRenderPass(
    labelGetter,
    renderPassLayout(colorAttachment, depthAttachment),
    colorAttachment,
    clearColor,
    depthAttachment,
    clearDepth,
    renderArea,
)
