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

package net.ccbluex.liquidbounce.utils.render

import com.google.common.base.Suppliers
import com.google.common.util.concurrent.Runnables
import com.mojang.renderpearl.api.GpuFormat
import com.mojang.renderpearl.api.buffers.GpuBuffer
import com.mojang.renderpearl.api.buffers.GpuBufferSlice
import com.mojang.blaze3d.buffers.Std140Builder
import com.mojang.blaze3d.buffers.Std140SizeCalculator
import com.mojang.blaze3d.pipeline.RenderPipeline
import com.mojang.blaze3d.pipeline.RenderTarget
import com.mojang.blaze3d.platform.NativeImage
import com.mojang.renderpearl.api.device.GpuDevice
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.renderpearl.api.textures.GpuSampler
import com.mojang.renderpearl.api.textures.GpuTexture
import com.mojang.renderpearl.api.textures.GpuTextureView
import com.mojang.blaze3d.vertex.BufferBuilder
import com.mojang.blaze3d.vertex.ByteBufferBuilder
import com.mojang.blaze3d.vertex.PoseStack
import it.unimi.dsi.fastutil.ints.IntArrays
import net.ccbluex.liquidbounce.render.engine.type.Color4b
import net.ccbluex.liquidbounce.utils.client.gpuDevice
import net.ccbluex.liquidbounce.utils.client.mc
import net.ccbluex.liquidbounce.utils.io.ensurePngOrConvertJpeg
import net.minecraft.client.gui.render.TextureSetup
import net.minecraft.client.renderer.texture.ExternalTextureProvider
import net.minecraft.client.renderer.texture.TextureHandle
import net.minecraft.client.renderer.texture.TextureResources
import net.minecraft.resources.Identifier
import net.minecraft.util.ARGB
import net.minecraft.util.Util
import okio.BufferedSource
import okio.buffer
import okio.source
import org.lwjgl.system.MemoryUtil
import java.awt.image.BufferedImage
import java.awt.image.DataBufferInt
import java.awt.image.SinglePixelPackedSampleModel
import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.IntBuffer
import java.util.concurrent.CompletableFuture
import java.util.function.Supplier

fun PoseStack.reset() {
    while (!isEmpty) popPose()
    setIdentity()
}

inline fun ByteBufferBuilder.begin(pipeline: RenderPipeline): BufferBuilder =
    BufferBuilder(
        this,
        pipeline.primitiveTopology,
        requireNotNull(pipeline.getVertexFormatBinding(0)) {
            "Pipeline ${pipeline.location} has no vertex format binding"
        },
    )

inline fun GpuTexture.clearColor(color: Color4b = Color4b.TRANSPARENT) =
    gpuDevice.createCommandEncoder().clearColorTexture(this, color.toVector4f())

inline fun GpuTexture.clearDepth(depth: Double = 0.0) =
    gpuDevice.createCommandEncoder().clearDepthTexture(this, depth)

fun RenderTarget.clearColorAndDepth(color: Color4b = Color4b.TRANSPARENT, depth: Double = 0.0) {
    val colorAttachment = colorTexture
    val depthAttachment = depthTexture.takeIf { hasDepth() }

    when {
        colorAttachment != null && depthAttachment != null ->
            gpuDevice.createCommandEncoder().clearColorAndDepthTextures(
                colorAttachment, color.toVector4f(), depthAttachment, depth
            )
        colorAttachment != null -> colorAttachment.clearColor(color)
        depthAttachment != null -> depthAttachment.clearDepth(depth)
    }
}

inline fun GpuTexture.asView(baseMipLevel: Int = 0, mipLevels: Int = this.mipLevels): GpuTextureView =
    gpuDevice.createTextureView(this, baseMipLevel, mipLevels)

inline fun GpuBuffer.mapBuffer(read: Boolean = false, write: Boolean = false): GpuBufferSlice.MappedView =
    this.map(read, write)

inline fun GpuBufferSlice.mapBuffer(read: Boolean = false, write: Boolean = false): GpuBufferSlice.MappedView =
    this.map(read, write)

fun GpuBuffer.readFully(): ByteBuffer = read(0L, this.size())

/**
 * @receiver Should have flag [GpuBuffer.USAGE_MAP_READ]
 * @return A [ByteBuffer] allocated with [MemoryUtil]
 */
fun GpuBuffer.read(offset: Long, length: Long): ByteBuffer = this.map(offset, length, true, false).use {
    val source = it.data
    val result = MemoryUtil.memAlloc(source.remaining())
    try {
        MemoryUtil.memCopy(
            MemoryUtil.memAddress(source),
            MemoryUtil.memAddress(result),
            result.remaining().toLong(),
        )
        result
    } catch (t: Throwable) {
        MemoryUtil.memFree(result)
        throw t
    }
}

inline fun GpuBufferSlice.write(byteBuffer: ByteBuffer) =
    gpuDevice.createCommandEncoder().writeToBuffer(this, byteBuffer)

inline fun GpuBufferSlice.copyFrom(source: GpuBufferSlice) =
    gpuDevice.createCommandEncoder().copyToBuffer(source, this)

/**
 * Creates a 2D texture matching the size and channel layout of this image.
 *
 * @param upload whether the pixel data is written to the texture right away
 */
@JvmOverloads
fun NativeImage.createGpuTexture(
    labelGetter: Supplier<String>? = null,
    usage: @GpuTexture.Usage Int = 0,
    upload: Boolean = false,
): GpuTexture {
    val texture = gpuDevice.createTexture(
        labelGetter,
        GpuTexture.USAGE_COPY_DST or usage,
        format().toGpuFormat(),
        width, height,
        1, 1,
    )

    if (upload) {
        try {
            writeToGpuTexture(gpuDevice.createCommandEncoder(), texture)
        } catch (throwable: Throwable) {
            texture.close()
            throw throwable
        }
    }

    return texture
}

private fun NativeImage.Format.toGpuFormat(): GpuFormat = when (this) {
    NativeImage.Format.RGBA -> GpuFormat.RGBA8_UNORM
    NativeImage.Format.RGB -> GpuFormat.RGB8_UNORM
    NativeImage.Format.LUMINANCE -> GpuFormat.R8_UNORM
    NativeImage.Format.LUMINANCE_ALPHA -> GpuFormat.RG8_UNORM
}

/**
 * Uploads rows `[y, y + height)` of [source] into the same rows of this texture.
 *
 * Only whole rows can be written: the official write API takes the source row pitch from the copy
 * width, so a narrower sub-rectangle would be read with the wrong stride.
 */
fun GpuTexture.writeRows(
    source: NativeImage,
    y: Int,
    height: Int,
    mipLevel: Int = 0,
    depthOrLayer: Int = 0,
) {
    val width = getWidth(mipLevel)
    require(source.width == width) {
        "Source image width (${source.width}) must match the texture width ($width)"
    }

    val bytes = source.pixelBytes
    bytes.position(y * (bytes.capacity() / source.height))
    gpuDevice.createCommandEncoder().writeToTexture(
        this, bytes, mipLevel, depthOrLayer, 0, y, width, height
    )
}

inline fun GpuTexture.copyTo(
    destination: GpuBuffer,
    offset: Long = 0L,
    mipLevel: Int = 0,
    x: Int = 0,
    y: Int = 0,
    width: Int = getWidth(mipLevel),
    height: Int = getHeight(mipLevel),
    callback: Runnable = Runnables.doNothing(),
) {
    gpuDevice.createCommandEncoder().copyTextureToBuffer(
        this, destination, offset, mipLevel,
        x, y, width, height,
    )
    RenderSystem.queueFencedTask(callback)
}

fun GpuTexture.asyncCopyTo(
    destination: GpuBuffer,
    offset: Long = 0L,
    mipLevel: Int = 0,
    x: Int = 0,
    y: Int = 0,
    width: Int = getWidth(mipLevel),
    height: Int = getHeight(mipLevel),
): CompletableFuture<*> {
    val future = CompletableFuture<Any?>()
    copyTo(destination, offset, mipLevel, x, y, width, height) { future.complete(null) }
    return future
}

@JvmOverloads
fun GpuTexture.copyFully(
    labelGetter: Supplier<String>? = null,
    usage: @GpuTexture.Usage Int = 0,
): GpuTexture {
    val dest = gpuDevice.createTexture(
        labelGetter,
        GpuTexture.USAGE_COPY_DST or usage,
        format,
        getWidth(0), getHeight(0),
        depthOrLayers, mipLevels,
    )

    for (mipLevel in 0 until mipLevels) {
        dest.copyFrom(this, mipLevel)
    }

    return dest
}

@Suppress("LongParameterList")
inline fun GpuTexture.copyFrom(
    source: GpuTexture,
    mipLevel: Int = 0,
    intoX: Int = 0,
    intoY: Int = 0,
    sourceX: Int = 0,
    sourceY: Int = 0,
    width: Int = source.getWidth(mipLevel),
    height: Int = source.getHeight(mipLevel),
) = gpuDevice.createCommandEncoder().copyTextureToTexture(
    source, this, mipLevel, intoX, intoY, sourceX, sourceY, width, height
)

fun GpuTexture.saveToFile(file: File): CompletableFuture<*> =
    this.toNativeImage().thenAcceptAsync({ nativeImage ->
        nativeImage.writeToFile(file)
        nativeImage.close()
    }, Util.ioPool())

private fun GpuBufferSlice.readNativeImageRGBA(
    width: Int,
    height: Int,
    shouldFlipY: Boolean,
    destination: NativeImage = NativeImage(width, height, false),
): NativeImage {
    this.mapBuffer(read = true, write = false).use { mappedView ->
        for (y in 0..<height) {
            val row = if (shouldFlipY) height - y - 1 else y
            for (x in 0..<width) {
                val abgr = mappedView.data().getInt((x + y * width) * GpuFormat.RGBA8_UNORM.blockSize())
                destination.setPixelABGR(x, row, abgr)
            }
        }
    }
    return destination
}

/**
 * @see net.minecraft.client.Screenshot.takeScreenshot
 */
@JvmOverloads
fun GpuTexture.toNativeImage(mipLevel: Int = 0, shouldFlipY: Boolean = true): CompletableFuture<NativeImage> {
    val width = this.getWidth(mipLevel)
    val height = this.getHeight(mipLevel)
    val pixelSize = this.format.blockSize()
    val gpuBuffer = gpuDevice.createBuffer(
        { "PixelBuffer - " + (this.label ?: "Anonymous") },
        GpuBuffer.USAGE_MAP_READ or GpuBuffer.USAGE_COPY_DST,
        width * height * pixelSize.toLong()
    )

    val future = CompletableFuture<NativeImage>()

    this.copyTo(gpuBuffer, mipLevel = mipLevel) {
        try {
            future.complete(gpuBuffer.slice().readNativeImageRGBA(width, height, shouldFlipY))
        } catch (throwable: Throwable) {
            future.completeExceptionally(throwable)
        } finally {
            gpuBuffer.close()
        }
    }

    return future
}

@JvmOverloads
fun GpuTexture.toBufferedImage(mipLevel: Int = 0): CompletableFuture<BufferedImage> {
    val width = this.getWidth(mipLevel)
    val height = this.getHeight(mipLevel)
    val pixelSize = this.format.blockSize()
    val gpuBuffer = gpuDevice.createBuffer(
        { "PixelBuffer - " + (this.label ?: "Anonymous") },
        GpuBuffer.USAGE_MAP_READ or GpuBuffer.USAGE_COPY_DST,
        width * height * pixelSize.toLong()
    )

    val future = CompletableFuture<BufferedImage>()
    this.copyTo(gpuBuffer, mipLevel = mipLevel) {
        try {
            gpuBuffer.mapBuffer(read = true, write = false).use { mappedView ->
                val bufferedImage = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB)
                for (y in 0..<height) {
                    for (x in 0..<width) {
                        val abgr = mappedView.data().getInt((x + y * width) * pixelSize)
                        bufferedImage.setRGB(x, height - y - 1, ARGB.fromABGR(abgr))
                    }
                }
                future.complete(bufferedImage)
            }
        } catch (throwable: Throwable) {
            future.completeExceptionally(throwable)
        } finally {
            gpuBuffer.close()
        }
    }

    return future
}

fun NativeImage.toBufferedImage(): BufferedImage {
    val bufferedImage = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB)

    bufferedImage.setRGB(
        0,
        0,
        width,
        height,
        pixels,
        0,
        width
    )

    return bufferedImage
}

fun BufferedImage.toNativeImage(): NativeImage {
    val nativeImage = NativeImage(NativeImage.Format.RGBA, this.width, this.height, false)

    try {
        copyToNativeImage(nativeImage, width = width, height = height)
    } catch (throwable: Throwable) {
        nativeImage.close()
        throw throwable
    }

    return nativeImage
}

@Suppress("LongParameterList")
fun BufferedImage.copyToNativeImage(
    target: NativeImage,
    sourceX: Int = 0,
    sourceY: Int = 0,
    targetX: Int = 0,
    targetY: Int = 0,
    width: Int = this.width,
    height: Int = this.height,
    scratchBuffer: IntArray = IntArrays.EMPTY_ARRAY,
): IntArray {
    require(!target.isClosed) { "Target image is closed" }
    require(target.format() == NativeImage.Format.RGBA) { "Target image must use RGBA format" }
    require(width >= 0 && height >= 0) { "Copy dimensions must not be negative" }
    require(sourceX >= 0 && sourceY >= 0 && width <= this.width - sourceX && height <= this.height - sourceY) {
        "Source rectangle is outside the BufferedImage"
    }
    require(targetX >= 0 && targetY >= 0 && width <= target.width - targetX && height <= target.height - targetY) {
        "Target rectangle is outside the NativeImage"
    }

    val targetPixels = MemoryUtil.memIntBuffer(target.pointer, target.width * target.height)
    val dataBuffer = raster.dataBuffer
    val sampleModel = raster.sampleModel

    if (type == BufferedImage.TYPE_INT_ARGB &&
        dataBuffer is DataBufferInt && sampleModel is SinglePixelPackedSampleModel
    ) {
        val sourcePixels = dataBuffer.data
        val sourceOffset = dataBuffer.offset +
            (sourceY - raster.sampleModelTranslateY) * sampleModel.scanlineStride +
            sourceX - raster.sampleModelTranslateX

        copyArgbRows(
            sourcePixels,
            sourceOffset,
            sampleModel.scanlineStride,
            targetPixels,
            targetX + targetY * target.width,
            target.width,
            width,
            height,
        )
        return scratchBuffer
    }

    val requiredSize = width * height
    val argbPixels = scratchBuffer.takeIf { it.size >= requiredSize } ?: IntArray(requiredSize)
    getRGB(sourceX, sourceY, width, height, argbPixels, 0, width)
    copyArgbRows(
        argbPixels,
        0,
        width,
        targetPixels,
        targetX + targetY * target.width,
        target.width,
        width,
        height,
    )
    return argbPixels
}

private fun copyArgbRows(
    source: IntArray,
    sourceOffset: Int,
    sourceStride: Int,
    target: IntBuffer,
    targetOffset: Int,
    targetStride: Int,
    width: Int,
    height: Int,
) {
    for (y in 0 until height) {
        val sourceRow = sourceOffset + y * sourceStride
        val targetRow = targetOffset + y * targetStride
        for (x in 0 until width) {
            target.put(targetRow + x, ARGB.toABGR(source[sourceRow + x]))
        }
    }
}

/**
 * Should be called from main thread.
 */
fun NativeImage.registerTexture(identifier: Identifier): TextureResources {
    val texture = asTexture(identifier::toString)
    mc.textureManager.registerProvider(identifier, ExternalTextureProvider(texture))
    return texture
}

/**
 * Read and close stream. Accepts PNG.
 */
inline fun InputStream.readNativeImage(): NativeImage = NativeImage.read(this)

/**
 * Read and close source. Accepts JPEG and PNG.
 */
fun BufferedSource.readNativeImage(): NativeImage =
    use { source -> source.ensurePngOrConvertJpeg().inputStream().readNativeImage() }

/**
 * Read from file. Accepts JPEG and PNG.
 */
fun File.readNativeImage(): NativeImage =
    this.source().buffer().readNativeImage()

inline fun NativeImage.asTexture(
    name: String = "Texture NativeImage@${this.hashCode().toString(16)} (${this.width}x${this.height})",
): TextureResources = TextureResources.from2dImage(Suppliers.ofInstance(name), this)

@JvmOverloads
fun NativeImage.asTexture(
    nameSupplier: Supplier<String> = Supplier {
        "Texture NativeImage@${this.hashCode().toString(16)} (${this.width}x${this.height})"
    },
): TextureResources = TextureResources.from2dImage(nameSupplier, this)

val TextureHandle.textureSetup: TextureSetup
    get() = TextureSetup.singleTexture(textureView(), sampler())

inline fun GpuTextureView.asTextureSetup(sampler: GpuSampler): TextureSetup =
    TextureSetup.singleTexture(this, sampler)

inline fun ByteBuffer.toGpuBuffer(
    labelGetter: Supplier<String>? = null,
    usage: @GpuBuffer.Usage Int,
): GpuBuffer = gpuDevice.createBuffer(labelGetter, usage, this)

@JvmInline
value class KStd140SizeCalculator(val j: Std140SizeCalculator) {
    inline val float: Unit
        get() {
            j.putFloat()
        }
    inline val int: Unit
        get() {
            j.putInt()
        }
    inline val vec2: Unit
        get() {
            j.putVec2()
        }
    inline val ivec2: Unit
        get() {
            j.putIVec2()
        }
    inline val vec3: Unit
        get() {
            j.putVec3()
        }
    inline val ivec3: Unit
        get() {
            j.putIVec3()
        }
    inline val vec4: Unit
        get() {
            j.putVec4()
        }
    inline val ivec4: Unit
        get() {
            j.putIVec4()
        }
    inline val mat4f: Unit
        get() {
            j.putMat4f()
        }

    inline fun align(alignedSize: Int) {
        j.align(alignedSize)
    }

    inline operator fun Unit.plus(other: Unit) = Unit

    inline fun get() = j.get()
}

inline fun std140Size(block: KStd140SizeCalculator.() -> Unit): Int =
    KStd140SizeCalculator(Std140SizeCalculator()).apply(block).get()

inline fun GpuDevice.createUbo(
    labelGetter: Supplier<String>? = null,
    std140Size: KStd140SizeCalculator.() -> Unit,
): GpuBuffer =
    createBuffer(
        labelGetter,
        GpuBuffer.USAGE_UNIFORM or GpuBuffer.USAGE_MAP_WRITE,
        std140Size(std140Size).toLong()
    )

inline fun ByteBuffer.writeStd140(action: Std140Builder.() -> Unit) {
    Std140Builder.intoBuffer(this).apply(action)
}

inline fun GpuBufferSlice.writeStd140(action: Std140Builder.() -> Unit): GpuBufferSlice =
    this.mapBuffer(read = false, write = true).use {
        it.data().writeStd140(action)

        this
    }

inline fun Std140Builder.putVec4(color: Color4b): Std140Builder =
    putVec4(color.r / 255f, color.g / 255f, color.b / 255f, color.a / 255f)
