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

import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.blaze3d.vertex.VertexConsumer
import com.mojang.renderpearl.api.textures.FilterMode
import com.mojang.renderpearl.api.textures.GpuSampler
import com.mojang.renderpearl.api.textures.GpuTexture
import com.mojang.renderpearl.api.textures.GpuTextureView
import net.ccbluex.fastutil.objectObjectMapOf
import net.ccbluex.liquidbounce.render.engine.type.Color4b
import net.ccbluex.liquidbounce.render.utils.UnitCircle
import net.ccbluex.liquidbounce.utils.client.gpuDevice
import net.ccbluex.liquidbounce.utils.render.copyFrom
import net.ccbluex.liquidbounce.utils.render.copyFully
import net.minecraft.client.renderer.texture.TextureHandle

fun WorldRenderEnvironment.drawTorus(radius: Float, thickness: Float, color: Color4b, reflectivity: Float) {
    SceneCopy.update(this)

    val argb = color.argb
    drawCustomMesh(ClientRenderPipelines.Torus, objectObjectMapOf("Scene", SceneCopy)) { pose ->
        for (i in 0..<UnitCircle.CIRCLE_RES) {
            for (j in 0..<UnitCircle.CIRCLE_RES) {
                torusVertex(pose, i, j, radius, thickness, argb, reflectivity)
                torusVertex(pose, i, j + 1, radius, thickness, argb, reflectivity)
                torusVertex(pose, i + 1, j + 1, radius, thickness, argb, reflectivity)
                torusVertex(pose, i + 1, j, radius, thickness, argb, reflectivity)
            }
        }
    }
}

private fun VertexConsumer.torusVertex(
    pose: PoseStack.Pose,
    i: Int,
    j: Int,
    radius: Float,
    thickness: Float,
    argb: Int,
    reflectivity: Float,
) {
    val cosU = UnitCircle.POINTS[i * 2]
    val sinU = UnitCircle.POINTS[i * 2 + 1]
    val cosV = UnitCircle.POINTS[j * 2]
    val sinV = UnitCircle.POINTS[j * 2 + 1]
    val normalX = cosV * cosU
    val normalZ = cosV * sinU

    addVertex(pose, cosU * radius + normalX * thickness, sinV * thickness, sinU * radius + normalZ * thickness)
        .setUv(reflectivity, 0f)
        .setColor(argb)
        .setNormal(pose, normalX, sinV, normalZ)
}

private object SceneCopy : TextureHandle {

    private var copiedFor: WorldRenderEnvironment? = null
    private var copy: GpuTexture? = null
    private lateinit var view: GpuTextureView

    private val sampler: GpuSampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR)

    override fun textureView(): GpuTextureView = view

    override fun sampler(): GpuSampler = sampler

    fun update(environment: WorldRenderEnvironment) {
        if (copiedFor === environment) {
            return
        }
        copiedFor = environment

        val source = environment.renderTarget.colorTexture!!
        val existing: GpuTexture? = copy
        if (existing != null && existing.getWidth(0) == source.getWidth(0) &&
            existing.getHeight(0) == source.getHeight(0)
        ) {
            existing.copyFrom(source)
            return
        }

        if (existing != null) {
            view.close()
            existing.close()
        }
        val newCopy = source.copyFully({ "Torus scene" }, GpuTexture.USAGE_TEXTURE_BINDING)
        copy = newCopy
        view = gpuDevice.createTextureView(newCopy)
    }
}
