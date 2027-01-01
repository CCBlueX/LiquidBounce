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

package net.ccbluex.liquidbounce.render

import com.mojang.blaze3d.pipeline.ShaderSource
import com.mojang.renderpearl.api.pipeline.ShaderType
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap
import net.ccbluex.liquidbounce.LiquidBounce
import net.minecraft.resources.Identifier

internal fun String.withTerrainFogOpacity(id: Identifier): String {
    val fogValue = "float fogValue = max(environmentalValue, renderDistanceValue)"
    return when (id.toString()) {
        "minecraft:core/terrain" -> replace(fogValue, "$fogValue * FogColor.a")
        "sodium:blocks/block_layer_opaque" -> replace(fogValue, "$fogValue * u_FogColor.a")
        else -> this
    }
}

sealed class ClientShaders(val type: ShaderType) : ShaderSource {

    private val shaders = Object2ObjectOpenHashMap<Identifier, String>()

    protected operator fun String.invoke(path: String): Identifier = newShader("${type.getName()}/${this}", path = path)

    object Vertex : ClientShaders(ShaderType.VERTEX) {

        @JvmField
        val PlainPosTex = "plain_pos_tex"("shaders/position_tex.vert")

        @JvmField
        val PosRelativeToCamera = "pos_relative_to_camera"("shaders/relative_to_camera/position.vsh")

        @JvmField
        val PosColorRelativeToCamera = "pos_color_relative_to_camera"("shaders/relative_to_camera/position_color.vsh")

        @JvmField
        val Sobel = "sobel"("shaders/sobel.vert")

        @JvmField
        val PlainProjection = "plane_projection"("shaders/plane_projection.vert")

        @JvmField
        val Circle = "circle"("shaders/circle/circle.vsh")

        @JvmField
        val GuiCircleLut = "gui_circle_lut"("shaders/circle/gui_circle_lut.vsh")

        @JvmField
        val GuiRoundedRect = "gui_rounded_rect"("shaders/gui/rounded_rect.vsh")

        @JvmField
        val GuiArrow = "gui_arrow"("shaders/gui/arrow.vsh")

        @JvmField
        val GradientCircle = "gradient_circle"("shaders/circle/gradient_circle.vsh")

        @JvmField
        val ScreenQuad = "screenquad"("shaders/screenquad.vert")

        @JvmField
        val Torus = "torus"("shaders/torus/torus.vsh")

    }

    object Fragment : ClientShaders(ShaderType.FRAGMENT) {

        @JvmField
        val BgraPosTex = "bgra_pos_tex_color"("shaders/bgra_position_tex_color.frag")

        @JvmField
        val FontMask = "font_mask"("shaders/font_mask.frag")

        @JvmField
        val PosRelativeToCamera = "pos_relative_to_camera"("shaders/relative_to_camera/position.fsh")

        @JvmField
        val Blit = "blit"("shaders/blit.frag")

        @JvmField
        val Chams = "chams"("shaders/chams.frag")

        @JvmField
        val ChamsSplit = "chams_split"("shaders/chams_split.frag")

        @JvmField
        val Blend = "blend"("shaders/blend.frag")

        @JvmField
        val ColorGrading = "color_grading"("shaders/color_grading.frag")

        @JvmField
        val GuiBlurH = "blur_h"("shaders/blur/ui_blur_h.frag")

        @JvmField
        val GuiBlurV = "blur_v"("shaders/blur/ui_blur_v.frag")

        @JvmField
        val DistanceBlur = "distance_blur"("shaders/blur/distance_blur.frag")

        @JvmField
        val Glow = "glow"("shaders/glow/glow.frag")

        @JvmField
        val ItemChamsEffects = "item_chams_effects"("shaders/item_chams/effects.frag")

        @JvmField
        val ItemChamsRecolor = "item_chams_recolor"("shaders/item_chams/recolor.frag")

        @JvmField
        val ItemChamsTrail = "item_chams_trail"("shaders/item_chams/trail.frag")

        @JvmField
        val RoundedRect = "rounded_rect"("shaders/circle/rounded_rect.fsh")

        @JvmField
        val GuiCircleLut = "gui_circle_lut"("shaders/circle/gui_circle_lut.fsh")

        @JvmField
        val GuiRoundedRect = "gui_rounded_rect"("shaders/gui/rounded_rect.fsh")

        @JvmField
        val GuiArrow = "gui_arrow"("shaders/gui/arrow.fsh")

        @JvmField
        val GradientCircle = "gradient_circle"("shaders/circle/gradient_circle.fsh")

        @JvmField
        val HeartSDF = "heart_sdf"("shaders/heart/heart.fsh")

        @JvmField
        val Torus = "torus"("shaders/torus/torus.fsh")

        @JvmField
        val EffectRows = "effect/rows"("shaders/effect/field_rows.frag")

        @JvmField
        val EffectColumns = "effect/columns"("shaders/effect/field_columns.frag")

        @JvmField
        val EffectMask = "effect/mask"("shaders/effect/mask.frag")

        @JvmField
        val EffectCombine = "effect/combine"("shaders/effect/combine.frag")

        @JvmField
        val EffectSmooth = "effect/smooth"("shaders/effect/styles/smooth.frag")

        @JvmField
        val EffectOutline = "effect/outline"("shaders/effect/styles/outline.frag")

        @JvmField
        val EffectNeon = "effect/neon"("shaders/effect/styles/neon.frag")

        @JvmField
        val EffectRainbow = "effect/rainbow"("shaders/effect/styles/rainbow.frag")

        @JvmField
        val EffectRipple = "effect/ripple"("shaders/effect/styles/ripple.frag")

        @JvmField
        val EffectHologram = "effect/hologram"("shaders/effect/styles/hologram.frag")

        @JvmField
        val EffectHalftone = "effect/halftone"("shaders/effect/styles/halftone.frag")

        @JvmField
        val EffectChromatic = "effect/chromatic"("shaders/effect/styles/chromatic.frag")

        @JvmField
        val EffectAura = "effect/aura"("shaders/effect/styles/aura.frag")

    }

    private fun newShader(id: String, path: String): Identifier {
        val k = LiquidBounce.identifier("shader/$id")
        shaders.put(
            k,
            LiquidBounce.resourceToString(path),
        )?.let { error("Duplicated shader: $k") }
        return k
    }

    override fun getShader(identifier: Identifier, type: ShaderType): String? {
        if (type != this.type) return null
        return shaders[identifier]
    }

    override fun getInclude(id: Identifier): ShaderSource.CachedIncludeSource? = null

    override fun close() = Unit

    companion object Source : ShaderSource {
        private val includes = mapOf(include("effect/effect.glsl"))

        override fun getShader(identifier: Identifier, shaderType: ShaderType): String? = when (shaderType) {
            ShaderType.VERTEX -> Vertex.getShader(identifier, shaderType)
            ShaderType.FRAGMENT -> Fragment.getShader(identifier, shaderType)
        }

        override fun getInclude(id: Identifier): ShaderSource.CachedIncludeSource? = includes[id]

        override fun close() = Unit

        /**
         * Shaders reach it as `#include <liquidbounce:[path]>`. The compiler keeps using the source once handed out,
         * so it is never freed.
         *
         * Read eagerly on class initialization: [getInclude] is called from a shaderc callback, and resolving the
         * source there crashes the JVM in the native to Java transition.
         */
        private fun include(path: String): Pair<Identifier, ShaderSource.CachedIncludeSource> {
            val id = LiquidBounce.identifier(path)
            return id to ShaderSource.CachedIncludeSource.create(id, LiquidBounce.resourceToString("shaders/$path"))
        }
    }

}
