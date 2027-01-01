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

import com.mojang.renderpearl.api.textures.GpuTexture
import net.ccbluex.liquidbounce.config.types.group.Mode
import net.ccbluex.liquidbounce.config.types.group.ModeValueGroup
import net.ccbluex.liquidbounce.config.types.group.ToggleableValueGroup
import net.ccbluex.liquidbounce.config.types.list.Tagged
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.features.module.modules.render.customambience.worldeffects.WorldParticles
import net.ccbluex.liquidbounce.render.engine.type.Color4b
import net.ccbluex.liquidbounce.utils.render.clearColor
import net.minecraft.client.renderer.fog.FogData
import net.minecraft.client.renderer.state.LightmapRenderState
import org.joml.Vector3fc
import org.joml.Vector4f

/**
 * CustomAmbience module
 *
 * Override the ambience of the game
 */
object ModuleCustomAmbience : ClientModule("CustomAmbience", ModuleCategories.RENDER, aliases = listOf("FogChanger")) {

    val weather = enumChoice("Weather", WeatherType.SNOWY)
    private val time = enumChoice("Time", TimeType.NIGHT)

    private object Precipitation : ToggleableValueGroup(this, "ModifyPrecipitation", true) {
        val gradient by float("Gradient", 0.7f, 0.1f..1f)
//        val layers by int("Layers", 3, 1..14)
    }

    /**
     * @see FogData
     */
    private object FogValueGroup : ToggleableValueGroup(this, "Fog", true) {

        val disableWorldFog by boolean("DisableWorldFog", false)

        object FogColorOverride : ToggleableValueGroup(this, "FogColorOverride", true) {
            val color by color("Color", Color4b.LIQUID_BOUNCE.alpha(201))
        }

        init {
            tree(FogColorOverride)
        }

        private val backgroundColor by color("BackgroundColor", Color4b.LIQUID_BOUNCE.alpha(201))

        private val environmental by floatRange("Environmental", 5f..40f, -16f..2048f)
        private val renderDistance by floatRange("RenderDistance", 230f..256f, 0f..1024f)
        private val skyEnd by float("SkyEnd", 40f, 0f..1024f)
        private val cloudEnd by float("CloudEnd", 40f, 0f..4096f)

        /**
         * @see net.ccbluex.liquidbounce.injection.mixins.minecraft.render.fog.MixinFogRenderer
         */
        fun modifyFogData(fogData: FogData) {
            if (!this.running) {
                return
            }

            fogData.environmentalStart = this.environmental.start
            fogData.environmentalEnd = this.environmental.endInclusive
            fogData.renderDistanceStart = this.renderDistance.start
            fogData.renderDistanceEnd = this.renderDistance.endInclusive
            fogData.skyEnd = this.skyEnd
            fogData.cloudEnd = this.cloudEnd
        }

        fun modifyClearColor(original: Vector4f): Vector4f {
            if (!this.running || backgroundColor.a == 0) {
                return original
            }

            return backgroundColor.toVector4f()
        }
    }

    /**
     * @see net.ccbluex.liquidbounce.injection.mixins.minecraft.render.MixinLightmap
     */
    private object CustomLightmap : ToggleableValueGroup(this, "CustomLightmap", true) {
        val mode = choices("Mode", 0) {
            arrayOf(EditorMode.SingleColor, EditorMode.Custom)
        }

        sealed class EditorMode(name: String) : Mode(name) {
            final override val parent: ModeValueGroup<*>
                get() = mode

            abstract fun edit(texture: GpuTexture, lightmapRenderState: LightmapRenderState): Boolean

            object SingleColor : EditorMode("SingleColor") {
                private val color by color("Color", Color4b.LIQUID_BOUNCE)

                override fun edit(texture: GpuTexture, lightmapRenderState: LightmapRenderState): Boolean {
                    texture.clearColor(color)
                    return true
                }
            }

            object Custom : EditorMode("Custom") {
                private val blockLightTint by color("BlockLightTint", Color4b.WHITE.alpha(0))
                private val skyLightColor by color("SkyLightColor", Color4b.LIQUID_BOUNCE.alpha(0))
                private val ambientColor by color("AmbientColor", Color4b.LIQUID_BOUNCE.alpha(0))
                private val nightVisionColor by color("NightVisionColor", Color4b.WHITE.alpha(0))

                override fun edit(texture: GpuTexture, lightmapRenderState: LightmapRenderState): Boolean {
                    if (!blockLightTint.isTransparent) {
                        lightmapRenderState.blockLightTint = blockLightTint.toRgbVector3f()
                    }
                    if (!skyLightColor.isTransparent) {
                        lightmapRenderState.skyLightColor = skyLightColor.toRgbVector3f()
                    }
                    if (!ambientColor.isTransparent) {
                        lightmapRenderState.ambientColor = ambientColor.toRgbVector3f()
                    }
                    if (!nightVisionColor.isTransparent) {
                        lightmapRenderState.nightVisionColor = nightVisionColor.toRgbVector3f()
                    }

                    return false
                }
            }

        }
    }

    private object SkyColor : ToggleableValueGroup(this, "SkyColor", false) {
        val color by color("Color", Color4b.LIQUID_BOUNCE)
    }

    @JvmStatic
    fun shouldDisableWorldFog() = FogValueGroup.running && FogValueGroup.disableWorldFog

    @JvmStatic
    fun applyFogColorOverride(dest: Vector4f): Boolean {
        if (!FogValueGroup.FogColorOverride.running) {
            return false
        }

        FogValueGroup.FogColorOverride.color.toVector4f(dest)
        return true
    }

    @JvmStatic
    fun modifyFogData(fogData: FogData) = FogValueGroup.modifyFogData(fogData)

    @JvmStatic
    fun modifyClearColor(original: Vector4f) = FogValueGroup.modifyClearColor(original)

    @JvmStatic
    fun modifyImprovedFog(original: Boolean) = original && !FogValueGroup.running

    @JvmStatic
    fun applyCustomLightmap(texture: GpuTexture, renderState: LightmapRenderState) =
        CustomLightmap.running && CustomLightmap.mode.activeMode.edit(texture, renderState)

    @JvmStatic
    fun modifySkyColor(original: Vector3fc) =
        if (SkyColor.running) SkyColor.color.toRgbVector3f() else original

    @JvmStatic
    fun modifyPrecipitationGradient(original: Float) =
        if (Precipitation.running && original != 0f) Precipitation.gradient else original

    init {
        tree(Precipitation)
        tree(FogValueGroup)
        tree(CustomLightmap)
        tree(SkyColor)
        tree(WorldParticles)
        tree(CustomAmbienceColorGrading)
        tree(CustomAmbienceDistanceBlur)
    }

    @JvmStatic
    fun getWorldClockTime(original: Long): Long {
        return if (running) {
            when (time.get()) {
                TimeType.NO_CHANGE -> original
                TimeType.DAWN -> 23041L
                TimeType.DAY -> 1000L
                TimeType.NOON -> 6000L
                TimeType.DUSK -> 12610L
                TimeType.NIGHT -> 13000L
                TimeType.MID_NIGHT -> 18000L
            }
        } else {
            original
        }
    }

    @Suppress("unused")
    enum class WeatherType(override val tag: String) : Tagged {
        NO_CHANGE("NoChange"),
        SUNNY("Sunny"),
        RAINY("Rainy"),
        SNOWY("Snowy"),
        THUNDER("Thunder")
    }

    enum class TimeType(override val tag: String) : Tagged {
        NO_CHANGE("NoChange"),
        DAWN("Dawn"),
        DAY("Day"),
        NOON("Noon"),
        DUSK("Dusk"),
        NIGHT("Night"),
        MID_NIGHT("MidNight")
    }

}
