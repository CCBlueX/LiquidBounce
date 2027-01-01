/*
 * This file is part of LiquidBounce (https://github.com/CCBlueX)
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

import com.mojang.blaze3d.platform.NativeImage
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.renderpearl.api.GpuFormat
import com.mojang.renderpearl.api.textures.AddressMode
import com.mojang.renderpearl.api.textures.FilterMode
import com.mojang.renderpearl.api.textures.GpuSampler
import com.mojang.renderpearl.api.textures.GpuTexture
import com.mojang.renderpearl.api.textures.GpuTextureView
import net.minecraft.client.gui.render.TextureSetup
import net.minecraft.client.renderer.texture.MipmapGenerator
import net.minecraft.client.renderer.texture.MipmapStrategy
import net.minecraft.client.renderer.texture.TextureHandle
import net.minecraft.resources.Identifier

/**
 * A splash image with mipmaps: splashes draw their images far smaller than they come, which aliases without.
 */
internal class SplashTexture(id: String, image: NativeImage) : TextureHandle, AutoCloseable {

    private val texture: GpuTexture = createTexture(id, image)
    val textureView: GpuTextureView = RenderSystem.getDevice().createTextureView(texture)
    val sampler: GpuSampler = RenderSystem.getSamplerCache().getSampler(
        AddressMode.CLAMP_TO_EDGE, AddressMode.CLAMP_TO_EDGE, FilterMode.LINEAR, FilterMode.LINEAR, true
    )

    val setup: TextureSetup = TextureSetup.singleTexture(textureView, sampler)

    override fun textureView() = textureView
    override fun sampler() = sampler

    override fun close() {
        textureView.close()
        texture.close()
    }

    private companion object {
        const val MAX_MIP_LEVEL = 6

        fun mipLevels(width: Int, height: Int) =
            (31 - Integer.numberOfLeadingZeros(minOf(width, height))).coerceIn(0, MAX_MIP_LEVEL)

        fun createTexture(id: String, image: NativeImage): GpuTexture {
            val levels = MipmapGenerator.generateMipLevels(
                Identifier.fromNamespaceAndPath(
                    "liquidbounce",
                    "splash/${id.lowercase().filter(Char::isLetterOrDigit)}",
                ),
                arrayOf(image),
                mipLevels(image.width, image.height),
                MipmapStrategy.MEAN,
                0f,
                image.computeTransparency(),
            )

            val device = RenderSystem.getDevice()
            val texture = device.createTexture(
                { "LiquidBounce splash $id" },
                GpuTexture.USAGE_COPY_DST or GpuTexture.USAGE_TEXTURE_BINDING,
                GpuFormat.RGBA8_UNORM,
                image.width,
                image.height,
                1,
                levels.size,
            )
            val encoder = device.createCommandEncoder()
            try {
                levels.forEachIndexed { level, mip -> mip.writeToGpuTexture(encoder, texture, level, 0, 0, 0) }
            } finally {
                // Level 0 is the bundle's image, which the bundle closes
                levels.drop(1).forEach(NativeImage::close)
            }

            return texture
        }
    }

}
