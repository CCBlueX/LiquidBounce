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

package net.ccbluex.liquidbounce.event.events

import com.mojang.blaze3d.pipeline.RenderTarget
import com.mojang.blaze3d.vertex.PoseStack
import net.ccbluex.liquidbounce.annotations.Tag
import net.ccbluex.liquidbounce.event.Event
import net.ccbluex.liquidbounce.features.addon.AddonApi
import net.ccbluex.liquidbounce.render.WorldRenderEnvironment
import net.ccbluex.liquidbounce.render.effect.ShaderLayer
import net.ccbluex.liquidbounce.render.getDynamicTransformsUniform
import net.ccbluex.liquidbounce.render.mesh.BatchCollector
import net.minecraft.client.Camera
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.renderer.SubmitNodeStorage
import org.joml.Matrix4fc

@Tag("gameRender")
object GameRenderEvent : Event()

@Tag("screenRender")
class ScreenRenderEvent(val context: GuiGraphicsExtractor) : Event() {
    val partialTicks: Float get() = context.deltaTracker().getGameTimeDeltaPartialTick(false)
}

@AddonApi
@Tag("worldRender")
class WorldRenderEvent(
    val poseStack: PoseStack,
    val camera: Camera,
    val partialTicks: Float,
    val renderTarget: RenderTarget,
) : Event(), AutoCloseable {

    @Deprecated("For scripts only", ReplaceWith("poseStack"))
    val matrixStack get() = poseStack

    private val batchCollector = BatchCollector()

    val environment = WorldRenderEnvironment(
        renderTarget = renderTarget,
        poseStack = poseStack,
        camera = camera,
        batchCollector = batchCollector,
    )

    /**
     * The shader layers drawn into during this frame.
     */
    internal val layers = ArrayList<ShaderLayer>()

    override fun close() {
        batchCollector.flush(
            renderTarget.colorTextureView!!,
            renderTarget.depthTextureView.takeIf { renderTarget.hasDepth() },
            getDynamicTransformsUniform(),
        )
        ShaderLayer.finish(layers, renderTarget)
    }

}

/**
 * Fired before vanilla collects level features into its [SubmitNodeStorage].
 */
@Tag("worldFeatureSubmit")
class WorldFeatureSubmitEvent(
    val poseStack: PoseStack,
    val camera: Camera,
    val submitNodeStorage: SubmitNodeStorage,
) : Event()

@AddonApi
@Tag("overlayRender")
class OverlayRenderEvent(
    val context: GuiGraphicsExtractor,
    val tickDelta: Float,
) : Event()
