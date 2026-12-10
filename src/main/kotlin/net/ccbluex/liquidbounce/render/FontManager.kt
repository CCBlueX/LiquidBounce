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

import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap
import it.unimi.dsi.fastutil.objects.ObjectOpenHashSet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.withContext
import net.ccbluex.liquidbounce.api.core.AsyncLazy
import net.ccbluex.liquidbounce.features.addon.AddonApi
import net.ccbluex.liquidbounce.integration.theme.ThemeManager
import net.ccbluex.liquidbounce.render.engine.font.FontGlyphPageManager
import net.ccbluex.liquidbounce.render.engine.font.PreparedFontGlyphPageManager
import net.ccbluex.liquidbounce.utils.client.clientLogger
import net.ccbluex.liquidbounce.utils.io.createFont
import net.minecraft.util.Util
import net.minecraft.util.Util.OS.LINUX
import net.minecraft.util.Util.OS.OSX
import net.minecraft.util.Util.OS.WINDOWS
import okio.Buffer
import java.awt.Font
import java.io.File
import java.io.InputStream
import java.util.concurrent.CompletableFuture

@AddonApi
object FontManager {

    private val logger = clientLogger("FontManager")

    /**
     * As fallback, we can use a common font that is available on all systems.
     */
    private val COMMON_FONT by AsyncLazy {
        runCatching {
            when (Util.getPlatform()) {
                WINDOWS -> systemFont("Segoe UI")
                OSX -> systemFont("Helvetica")
                LINUX -> systemFont("DejaVu Sans")
                else -> systemFont("Arial")
            }
        }.onFailure { throwable ->
            logger.error("Failed to load common font.", throwable)
        }.getOrNull() ?: systemFont("Arial")
    }

    /**
     * Default font for displaying CJK (Chinese, Japanese, Korean) characters.
     */
    private val CJK_FONT by AsyncLazy {
        runCatching {
            when (Util.getPlatform()) {
                WINDOWS -> systemFont("Microsoft YaHei")
                OSX -> systemFont("PingFang SC")
                LINUX -> systemFont("Noto Sans CJK")
                else -> null // No default CJK font available
            }
        }.onFailure { throwable ->
            logger.error("Failed to load CJK font.", throwable)
        }.getOrNull()
    }

    /**
     * All font faces that are known to the font manager.
     */
    internal val fontFaces = Object2ObjectOpenHashMap<String, FontFace>(8).apply {
        put(COMMON_FONT.name, COMMON_FONT)
    }

    private suspend fun addFontFace(fontFace: FontFace) = withContext(Dispatchers.Main) {
        if (fontFaces.put(fontFace.name, fontFace) != null) {
            logger.warn("FontFace ${fontFace.name} already exists, previous one has been replaced")
        }
    }

    /**
     * The active font renderer that all text rendering will be based on, in the font the theme names.
     */
    @JvmStatic
    val FONT_RENDERER
        get() = glyphManager.primaryFace.renderer

    /**
     * The active theme's `nativeFont`, else the included theme's, else a system font.
     */
    private val themeFontFace: FontFace
        get() = listOfNotNull(ThemeManager.theme, ThemeManager.includedTheme)
            .firstNotNullOfOrNull { theme -> theme.metadata.nativeFont?.let(::fontFace) }
            ?: COMMON_FONT

    /**
     * Since our font renderer does not support dynamic font size changes,
     * we will use 43 as the default font size.
     */
    const val DEFAULT_FONT_SIZE: Float = 43f

    private var _glyphManager: FontGlyphPageManager? = null

    /** False until the client's start has created the glyph manager, and for good when that failed. */
    internal val isLoaded get() = _glyphManager != null

    /**
     * The glyph manager that is responsible for managing the glyph pages.
     */
    val glyphManager: FontGlyphPageManager
        get() = requireNotNull(_glyphManager) { "Glyph manager was not initialized yet!" }

    /**
     * Returns the font by the given name.
     */
    fun fontFace(name: String) = fontFaces[name]

    internal fun prepareGlyphManager(): CompletableFuture<PreparedFontGlyphPageManager> {
        val registeredFonts = ObjectOpenHashSet(fontFaces.values)
        val primaryFace = themeFontFace
        val fallbackFonts = listOfNotNull(COMMON_FONT, CJK_FONT)
        return CompletableFuture.supplyAsync(
            { PreparedFontGlyphPageManager(registeredFonts, primaryFace, fallbackFonts) },
            Dispatchers.Default.asExecutor(),
        )
    }

    internal fun createGlyphManager(
        prepared: CompletableFuture<PreparedFontGlyphPageManager> = prepareGlyphManager(),
    ) {
        val glyphManager = prepared.join()
        _glyphManager?.close()
        _glyphManager = glyphManager.materialize()
    }

    /**
     * Rebuilds the glyph pages when the active theme draws with another font.
     */
    internal fun updateThemeFont() {
        val glyphManager = _glyphManager ?: return
        if (glyphManager.primaryFace !== themeFontFace) {
            createGlyphManager()
        }
    }

    internal fun closeGlyphManager() {
        _glyphManager?.close()
        _glyphManager = null
    }

    internal suspend fun queueFontFromFile(file: File) {
        try {
            if (!file.exists()) {
                logger.warn("Font file ${file.absolutePath} does not exist.")
                return
            }

            if (!file.extension.equals("ttf", ignoreCase = true)) {
                logger.warn("Font file ${file.absolutePath} is not a TrueType font.")
                return
            }

            val source = FontFace.Source.LocalFile(file)
            if (loadedOrNull(source) != null) {
                logger.warn("Font file ${file.absolutePath} is already loaded.")
                return
            }

            val font = file.createFont().deriveFont(DEFAULT_FONT_SIZE)

            // Name will consist of the font name and family. This makes it possible
            // to select the different styles of the font.
            val fontFace = FontFace(font.name, DEFAULT_FONT_SIZE, source)
            fontFace.fillDerivedStyles(font)
            addFontFace(fontFace)
        } catch (e: Exception) {
            logger.warn("Failed to load font from file ${file.absolutePath}", e)
        }
    }

    /**
     * Read and close the [stream] as font
     */
    suspend fun queueFontFromStream(stream: InputStream): Boolean {
        val buffer = Buffer()
        stream.use(buffer::readFrom)
        return queueFontFromBuffer(buffer)
    }

    suspend fun queueFontFromBuffer(buffer: Buffer): Boolean {
        val source = FontFace.Source.InMemory(buffer.sha256())
        if (loadedOrNull(source) != null) {
            logger.info("Skipping a font that is already loaded.")
            return false
        }

        val font = buffer.inputStream().createFont().deriveFont(DEFAULT_FONT_SIZE)
        val fontFace = FontFace(font.name, DEFAULT_FONT_SIZE, source)
        fontFace.fillDerivedStyles(font)
        addFontFace(fontFace)
        return true
    }

    private suspend fun systemFont(name: String): FontFace {
        val source = FontFace.Source.System(name)
        // Skip loaded check to prevent class init error
        val fontFace = FontFace(name, DEFAULT_FONT_SIZE, source)

        for (style in 0..3) {
            val font = Font(name, style, DEFAULT_FONT_SIZE.toInt())
            fontFace.fillStyle(font, style)
        }

        return fontFace
    }

    private fun loadedOrNull(source: FontFace.Source): FontFace? =
        fontFaces.values.firstOrNull { it.source == source }

}
