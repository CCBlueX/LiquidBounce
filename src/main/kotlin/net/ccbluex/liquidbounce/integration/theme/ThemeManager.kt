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
package net.ccbluex.liquidbounce.integration.theme

import kotlinx.coroutines.future.future
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import net.ccbluex.liquidbounce.LiquidBounce
import net.ccbluex.liquidbounce.api.core.renderScope
import net.ccbluex.liquidbounce.api.models.marketplace.MarketplaceItemType
import net.ccbluex.liquidbounce.config.ConfigSystem
import net.ccbluex.liquidbounce.config.types.Config
import net.ccbluex.liquidbounce.features.marketplace.MarketplaceManager
import net.ccbluex.liquidbounce.features.module.modules.render.ModuleClickGui
import net.ccbluex.liquidbounce.features.module.modules.render.ModuleHud
import net.ccbluex.liquidbounce.integration.backend.BrowserBackendManager
import net.ccbluex.liquidbounce.integration.backend.browser.Browser
import net.ccbluex.liquidbounce.integration.backend.browser.BrowserSettings
import net.ccbluex.liquidbounce.integration.backend.input.InputAcceptor
import net.ccbluex.liquidbounce.integration.screen.CustomScreenType
import net.ccbluex.liquidbounce.integration.screen.ScreenManager
import net.ccbluex.liquidbounce.integration.screen.impl.CustomStandaloneMinecraftScreen
import net.ccbluex.liquidbounce.render.FontManager
import net.ccbluex.liquidbounce.render.splash.Splash
import net.ccbluex.liquidbounce.utils.client.clientLogger
import net.ccbluex.liquidbounce.utils.client.env
import net.ccbluex.liquidbounce.utils.client.mc
import net.ccbluex.liquidbounce.utils.kotlin.SimpleReloadListener
import net.ccbluex.liquidbounce.utils.kotlin.handleUnrecoverable
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.ChatScreen
import java.io.File
import java.util.concurrent.CompletableFuture

object ThemeManager : Config("theme") {

    private val logger = clientLogger("ThemeManager")

    internal val themesFolder = File(ConfigSystem.rootFolder, "themes")

    private data class LoadedThemes(
        val themes: List<Theme> = emptyList(),
        val marketplaceThemes: Map<Int, Theme> = emptyMap(),
    )

    @Volatile
    private var loaded = LoadedThemes()

    val themes: List<Theme>
        get() = loaded.themes
    val themeIds get() = themes.map { theme -> theme.metadata.id }

    /**
     * The loaded theme of each subscribed marketplace theme, by item id.
     */
    internal val marketplaceThemes: Map<Int, Theme>
        get() = loaded.marketplaceThemes

    private val loadMutex = Mutex()

    private var currentTheme by text("Theme", "liquidbounce").onChanged {
        // Loading the config sets it before the themes are there
        if (themes.isNotEmpty()) {
            Splash.useTheme(theme)
        }
        // Update integration browser
        renderScope.launch {
            FontManager.updateThemeFont()
            ScreenManager.update()
            ModuleHud.reopen()
            ModuleClickGui.invalidate()
        }
    }

    internal var includedTheme: Theme? = null
        private set
    /**
     * Used for development.
     */
    private var temporaryTheme: Theme? = null

    var theme: Theme?
        get() = temporaryTheme
            ?: themes.find { theme -> theme.metadata.id.equals(currentTheme, true) }
            ?: includedTheme
        set(value) {
            if (value == null) return

            // When external, set as a temporary theme.
            if (value.origin.external) {
                temporaryTheme = value
                val includedTheme = includedTheme ?: return
                currentTheme = includedTheme.metadata.id
            } else {
                temporaryTheme = null
                currentTheme = value.metadata.id
            }

            // Switching to a remote theme can leave currentTheme unchanged
            renderScope.launch { FontManager.updateThemeFont() }
            mc.execute(ThemeSounds::sync)
            Splash.useTheme(theme)
        }

    val isThemeExternal: Boolean
        get() = theme?.origin?.external == true

    private val takesInputHandler = InputAcceptor {
        val screen = mc.gui.screen()
        screen != null && screen !is ChatScreen && screen !is CustomStandaloneMinecraftScreen
    }

    var shaderEnabled by boolean("Shader", false)
        .onChange { enabled ->
            if (enabled) {
                renderScope.launch {
                    theme?.compileShader()
                    includedTheme?.compileShader()
                }
            }

            return@onChange enabled
        }

    private val BASIC_MODE_OVERRIDE = env("LB_BASIC_MODE", "net.ccbluex.liquidbounce.ui.basicMode")?.toBoolean()
        ?: env("LB_UI_HIDE", "net.ccbluex.liquidbounce.ui.hide")?.toBoolean()?.also {
            logger.warn("LB_UI_HIDE is deprecated, use LB_BASIC_MODE instead.")
        }

    var basicMode by boolean("BasicMode", false)

    val isBasicMode get() = BASIC_MODE_OVERRIDE ?: basicMode

    /**
     * Reloads all loaded themes asynchronously.
     */
    internal val reloader = object : SimpleReloadListener.Sequenced {
        override fun children() = themes

        override fun onFinished(futures: List<*>) {
            logger.info("Reloaded ${futures.size} themes.")
        }
    }

    init {
        ConfigSystem.root(this)
    }

    suspend fun init() {
        // Load default theme
        includedTheme = Theme.load(Theme.Origin.RESOURCE, File(LiquidBounce.CLIENT_NAME.lowercase()))
    }

    suspend fun load() = loadMutex.withLock {
        val previous = themes
        loaded = loadThemes()
        mc.execute(ThemeSounds::sync)
        Splash.useTheme(theme)

        try {
            ModuleHud.updateThemes()
        } finally {
            previous.forEach { old ->
                if (themes.none { it === old }) old.retire()
            }
        }
        if (LiquidBounce.isInitialized) {
            FontManager.updateThemeFont()
            ScreenManager.update()
            ModuleHud.reopen()
            ModuleClickGui.invalidate()
        }
    }

    private suspend fun loadThemes(): LoadedThemes {
        val loadedThemes = mutableListOf<Theme>()
        val loadedMarketplaceThemes = HashMap<Int, Theme>()

        fun Theme.addIfUnloaded(): Boolean {
            val unloaded = loadedThemes.none { it.metadata.id.equals(this.metadata.id, true) }
            if (unloaded) {
                loadedThemes.add(this)
            } else {
                retire()
                logger.warn("Theme with ID '${this.metadata.id}' is already loaded, skipping duplicate.")
            }
            return unloaded
        }

        // 1st priority
        themesFolder.listFiles { it.isDirectory }
            ?.forEach { file ->
                if (file.name.equals("default", true)) {
                    return@forEach
                }

                runCatching {
                    Theme.load(Theme.Origin.LOCAL, file.relativeTo(themesFolder))
                        .addIfUnloaded()
                }.handleUnrecoverable().onFailure { err ->
                    logger.error("Failed to load theme '${file.name}'.", err)
                }
            }

        // 2nd priority
        MarketplaceManager.getSubscribedItemsOfType(MarketplaceItemType.THEME).forEach { item ->
            runCatching {
                val installationFolder = item.getInstallationFolder() ?: return@forEach
                val relativeFile = installationFolder.relativeTo(MarketplaceManager.marketplaceRoot)
                val theme = Theme.load(Theme.Origin.MARKETPLACE, relativeFile)
                if (theme.addIfUnloaded()) {
                    loadedMarketplaceThemes[item.id] = theme
                }
            }.handleUnrecoverable().onFailure { err ->
                logger.error("Failed to load theme '${item.name}'.", err)
            }
        }

        includedTheme?.let { theme -> loadedThemes += theme }

        return LoadedThemes(loadedThemes, loadedMarketplaceThemes)
    }

    /**
     * Open [Browser] with the given [CustomScreenType] and mark as static if [markAsStatic] is true.
     * This tab will be locked to 60 FPS since it is not input-aware.
     */
    fun openImmediate(
        customScreenType: CustomScreenType? = null,
        markAsStatic: Boolean = false,
        settings: BrowserSettings
    ): Browser {
        val backend = BrowserBackendManager.backend ?: error("Browser backend is not initialized.")

        return backend.createBrowser(
            getScreenLocation(customScreenType, markAsStatic).url,
            settings = settings
        )
    }

    /**
     * Open [Browser] with the given [CustomScreenType] and mark as static if [markAsStatic] is true.
     * This tab will be locked to the highest refresh rate since it is input-aware.
     */
    fun openInputAwareImmediate(
        customScreenType: CustomScreenType? = null,
        markAsStatic: Boolean = false,
        settings: BrowserSettings,
        priority: Short = 10,
        inputAcceptor: InputAcceptor = takesInputHandler
    ): Browser {
        val backend = BrowserBackendManager.backend ?: error("Browser backend is not initialized.")

        return backend.createBrowser(
            getScreenLocation(customScreenType, markAsStatic).url,
            settings = settings,
            priority = priority,
            inputAcceptor = inputAcceptor
        )
    }

    fun updateImmediate(
        browser: Browser?,
        customScreenType: CustomScreenType? = null,
        markAsStatic: Boolean = false
    ) {
        browser?.url = getScreenLocation(customScreenType, markAsStatic).url
    }

    fun getScreenLocation(customScreenType: CustomScreenType? = null, markAsStatic: Boolean = false): ScreenLocation {
        val theme = theme.takeIf { theme ->
            customScreenType == null || theme?.isSupported(customScreenType.routeName) == true
        } ?: includedTheme.takeIf { theme ->
            customScreenType == null || theme?.isSupported(customScreenType.routeName) == true
        } ?: error("No theme supports the route ${customScreenType?.routeName}")

        return ScreenLocation(
            theme,
            theme.getUrl(customScreenType?.routeName, markAsStatic)
        )
    }

    fun loadBackgroundAsync(): CompletableFuture<Unit> = renderScope.future {
        theme?.loadBackgroundImage()
        if (shaderEnabled) {
            theme?.compileShader()
        }
    }

    @Suppress("LongParameterList")
    fun drawBackground(
        context: GuiGraphicsExtractor,
        width: Int, height: Int,
        mouseX: Int, mouseY: Int,
        delta: Float,
    ): Boolean {
        val background = if (shaderEnabled) {
            theme?.backgroundShader
        } else {
            theme?.backgroundImage
        } ?: return false

        try {
            background.draw(context, width, height, mouseX, mouseY, delta)
            return true
        } catch (e: Exception) {
            if (shaderEnabled) {
                logger.warn("Failed to draw theme background, " +
                    "the shader may be invalid, disabling...", e)
                shaderEnabled = false
            } else {
                logger.warn("Failed to draw theme background", e)
            }
            return false
        }
    }

    data class ScreenLocation(val theme: Theme, val url: String)

}

