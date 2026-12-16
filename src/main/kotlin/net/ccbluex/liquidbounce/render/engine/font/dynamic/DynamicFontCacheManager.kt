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

package net.ccbluex.liquidbounce.render.engine.font.dynamic

import net.ccbluex.liquidbounce.annotations.ValueClassCandidate
import net.ccbluex.liquidbounce.render.engine.font.FontGlyph
import net.ccbluex.liquidbounce.render.engine.font.GlyphDescriptor
import net.ccbluex.liquidbounce.utils.client.logger
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread

class DynamicFontCacheManager(
    private val dynamicGlyphPage: DynamicGlyphPage,
) : AutoCloseable {

    private val glyphPageChangeBatches = ConcurrentLinkedQueue<List<ChangeOnAtlas>>()

    private val cacheData = ConcurrentHashMap<FontGlyph, CharCacheData>()

    private val requests = LinkedBlockingQueue<FontGlyph>()
    private val running = AtomicBoolean(false)

    @Volatile
    private var workerThread: Thread? = null

    fun requestGlyph(fontGlyph: FontGlyph) {
        val cacheObject = this.cacheData.computeIfAbsent(fontGlyph) { CharCacheData() }

        cacheObject.lastUsage.set(System.currentTimeMillis())

        if (cacheObject.cacheState.compareAndSet(UNCACHED, REQUESTED)) {
            this.requests.offer(fontGlyph)
        }
    }

    fun update(): List<ChangeOnAtlas> {
        if (this.glyphPageChangeBatches.isEmpty()) {
            return emptyList()
        }

        val changes = buildList {
            while (true) {
                val batch = glyphPageChangeBatches.poll() ?: break
                this.addAll(batch)
            }
        }

        // Freed slots were cleared on the CPU side and go up as well
        if (changes.isNotEmpty()) {
            uploadChanges(changes)
        }

        return changes
    }

    private fun uploadChanges(changes: List<ChangeOnAtlas>) {
        val rowRanges = mergeRowRanges(changes)

        if (rowRanges.isEmpty()) {
            return
        }

        val rows = rowRanges.sumOf { it.last - it.first + 1 }
        if (rowRanges.size > 15 || rows * 2 >= this.dynamicGlyphPage.atlasSize.height) {
            this.dynamicGlyphPage.texture.upload()
        } else {
            this.dynamicGlyphPage.texture.uploadRows(rowRanges)
        }
    }

    private fun mergeRowRanges(changes: List<ChangeOnAtlas>): List<IntRange> {
        val boxes = changes
            .mapNotNull { it.descriptor.renderInfo.atlasLocation?.pixelBoundingBox }
            .sortedBy { it.yMin }

        return buildList {
            var start = -1
            var end = -1

            for ((_, yMin1, _, yMax1) in boxes) {
                val yMin = yMin1.toInt()
                val yMax = yMax1.toInt()

                if (start < 0) {
                    start = yMin
                    end = yMax
                } else if (yMin <= end) {
                    end = maxOf(end, yMax)
                } else {
                    this += start until end
                    start = yMin
                    end = yMax
                }
            }

            if (start >= 0) {
                this += start until end
            }
        }
    }

    @Synchronized
    fun startThread() {
        check(workerThread == null) { "Dynamic font manager thread already started" }
        running.set(true)
        workerThread = thread(name = "lb-dynamic-font-manager", isDaemon = true) {
            while (running.get()) {
                try {
                    threadMainLoop()
                } catch (_: InterruptedException) {
                    break
                } catch (e: Throwable) {
                    logger.error("Error on dynamic font manager thread", e)
                }
            }
        }
    }

    private fun threadMainLoop() {
        val requestedChars = buildList {
            this.add(requests.take())
            requests.drainTo(this)
        }

        val unsuccessfulAllocations = tryAllocations(requestedChars)

        if (unsuccessfulAllocations.isEmpty()) {
            return
        }

        val stillUnsuccessfulAllocations = if (freeSpace()) {
            tryAllocations(unsuccessfulAllocations)
        } else {
            unsuccessfulAllocations
        }

        stillUnsuccessfulAllocations.forEach { dontRetryAllocationOf(it) }
    }

    private fun dontRetryAllocationOf(it: FontGlyph) {
        this.cacheData[it]!!.cacheState.set(BLOCKED)
    }

    private fun freeSpace(): Boolean {
        val now = System.currentTimeMillis()
        val removed = buildList {
            for ((glyphId, charCacheData) in cacheData) {
                if (charCacheData.cacheState.get() != CACHED ||
                        now - charCacheData.lastUsage.get() <= MAX_CACHE_TIME_MS) {
                    continue
                }

                val renderInfo = dynamicGlyphPage.free(glyphId)

                if (renderInfo != null) {
                    this += ChangeOnAtlas(glyphId, GlyphDescriptor(dynamicGlyphPage, renderInfo), removed = true)
                } else {
                    logger.warn("Character '${glyphId.codepoint}' was freed twice.")
                }

                charCacheData.cacheState.set(UNCACHED)
            }
        }

        if (removed.isEmpty()) {
            return false
        }

        this.glyphPageChangeBatches.add(removed)

        this.cacheData.values.forEach { cacheData ->
            cacheData.cacheState.compareAndSet(BLOCKED, UNCACHED)
        }

        return true
    }

    /**
     * Tries the given allocations, returns all allocations that failed.
     */
    private fun tryAllocations(requests: Iterable<FontGlyph>): Set<FontGlyph> {
        val unsuccessful = this.dynamicGlyphPage.tryAdd(requests)
        val added = buildList {
            requests.forEach {
                if (it !in unsuccessful) {
                    cacheData[it]!!.cacheState.set(CACHED)

                    val addedGlyph = dynamicGlyphPage.getGlyph(it)!!
                    this += ChangeOnAtlas(it, GlyphDescriptor(dynamicGlyphPage, addedGlyph), removed = false)
                }
            }
        }

        if (added.isNotEmpty()) {
            this.glyphPageChangeBatches.add(added)
        }

        return unsuccessful
    }

    @Synchronized
    override fun close() {
        if (!running.getAndSet(false)) {
            return
        }

        workerThread?.interrupt()
        workerThread?.join()
        workerThread = null
        requests.clear()
    }

    @ValueClassCandidate
    class ChangeOnAtlas(
        @JvmField val key: FontGlyph,
        @JvmField val descriptor: GlyphDescriptor,
        @JvmField val removed: Boolean,
    )
}

private const val MAX_CACHE_TIME_MS = 30 * 1000L

private const val UNCACHED = 0
private const val REQUESTED = 1
private const val CACHED = 2
private const val BLOCKED = 3

private class CharCacheData {
    /**
     * Possible values: [UNCACHED], [REQUESTED], [CACHED] and [BLOCKED]
     */
    val cacheState = AtomicInteger(UNCACHED)
    val lastUsage = AtomicLong(0L)
}
