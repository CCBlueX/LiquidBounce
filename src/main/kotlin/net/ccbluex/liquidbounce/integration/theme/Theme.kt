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

import com.google.gson.JsonObject
import com.mojang.blaze3d.platform.NativeImage
import com.mojang.blaze3d.systems.RenderSystem
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.future.await
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import net.ccbluex.liquidbounce.api.core.apiRetrofit
import net.ccbluex.liquidbounce.api.core.renderScope
import net.ccbluex.liquidbounce.config.types.group.ValueGroup
import net.ccbluex.liquidbounce.config.types.group.json
import net.ccbluex.liquidbounce.config.types.list.Tagged
import net.ccbluex.liquidbounce.event.EventManager
import net.ccbluex.liquidbounce.event.events.ThemeColorChangeEvent
import net.ccbluex.liquidbounce.features.marketplace.MarketplaceManager
import net.ccbluex.liquidbounce.integration.interop.ClientInteropServer
import net.ccbluex.liquidbounce.integration.interop.middleware.AuthConfig
import net.ccbluex.liquidbounce.integration.theme.component.HudComponent
import net.ccbluex.liquidbounce.integration.theme.component.HudComponentFactory
import net.ccbluex.liquidbounce.integration.theme.component.HudComponentFactory.JsonHudComponentFactory
import net.ccbluex.liquidbounce.render.FontManager
import net.ccbluex.liquidbounce.render.engine.type.Color4b
import net.ccbluex.liquidbounce.utils.client.clientLogger
import net.ccbluex.liquidbounce.utils.kotlin.SimpleReloadListener
import net.ccbluex.liquidbounce.utils.kotlin.handleUnrecoverable
import net.ccbluex.liquidbounce.utils.text.capitalize
import okio.Buffer
import retrofit2.create
import retrofit2.http.GET
import retrofit2.http.Path
import java.io.File
import java.util.Locale

/**
 * A web-based theme loaded from the provided URL.
 *
 * Can be local from [ClientInteropServer] or remote from the internet.
 */
@Suppress("TooManyFunctions")
class Theme private constructor(
    val origin: Origin,
    url: String,
    /** Where the theme lies on disk; null for themes from the client or the internet. */
    val folder: File? = null,
) :
    AutoCloseable, SimpleReloadListener.Sequenced {

    private val baseUrl = url.trimEnd('/')

    private val service = apiRetrofit(baseUrl).create<Service>()

    internal interface Service {
        @GET("metadata.json")
        suspend fun metadata(): ThemeMetadata

        @GET("components/{name}.json")
        suspend fun component(@Path("name") name: String): JsonHudComponentFactory

        @GET("fonts/{font}")
        suspend fun font(@Path("font") font: String): Buffer

        @GET("backgrounds/{background}.frag")
        suspend fun shader(@Path("background") background: String): String

        @GET("backgrounds/{background}.png")
        suspend fun background(@Path("background") background: String): NativeImage

        @GET("sounds/{name}.ogg")
        suspend fun sound(@Path("name") name: String): Buffer

        @GET("{path}")
        suspend fun file(@Path("path", encoded = true) path: String): Buffer
    }

    enum class Origin(override val tag: String, val external: Boolean) : Tagged {
        RESOURCE("resource", false),
        LOCAL("local", false),
        MARKETPLACE("marketplace", false),
        REMOTE("remote", true)
    }

    private var _metadata: ThemeMetadata? = null
    val metadata: ThemeMetadata
        get() = requireNotNull(_metadata) { "metadata not loaded" }

    private suspend fun loadMetadata() {
        try {
            _metadata = service.metadata().apply { checkNotNull() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.error("Failed to load theme metadata from origin ${origin.tag}", e)
            throw IllegalStateException("Failed to load theme metadata from origin ${origin.tag}", e)
        }
    }

    private var componentFactories: Map<String, HudComponentFactory>? = null
    private var componentSettings: ValueGroup? = null
    val components: List<HudComponent>
        get() = requireNotNull(componentSettings) { "components not loaded" }
            .inner.filterIsInstance<HudComponent>()

    private var _settings: ValueGroup? = null
    val settings: ValueGroup
        get() = requireNotNull(_settings) { "settings not loaded" }

    private var _colors: ValueGroup? = null
    val colors: ValueGroup
        get() = requireNotNull(_colors) { "colors not loaded" }

    private suspend fun loadComponents() {
        val componentFactoryList = withContext(Dispatchers.Default) {
            metadata.components.map { name ->
                async {
                    runCatching {
                        service.component(name.lowercase(Locale.US))
                    }.handleUnrecoverable().onFailure {
                        logger.warn("Failed to load component $name", it)
                    }.getOrNull()
                }
            }.awaitAll().filterNotNull()
        }

        componentFactories = buildMap {
            for (factory in componentFactoryList) {
                // Check for duplicated component names
                check(this.put(factory.name, factory) == null) {
                    "Found duplicated component name '${factory.name}' in theme '${metadata.name}'"
                }
            }
        }

        val initialComponents = requireNotNull(componentFactories).values.mapNotNull { factory ->
            createComponent(factory)
        }

        _settings = ValueGroup(metadata.id.capitalize()).apply {
            _colors = ValueGroup("Colors")
            metadata.colors?.let { values ->
                for ((name, value) in values) {
                    val color4b = Color4b.fromHex(value)
                    colors.color(name, color4b).apply {
                        onChanged { color ->
                            EventManager.callEvent(ThemeColorChangeEvent(metadata.id, name, color))
                        }
                    }
                }
            }
            tree(colors)

            metadata.values?.let { values ->
                for (value in values) {
                    json(value)
                }
            }

            componentSettings = ComponentSettings().also { settings ->
                initialComponents.forEach(settings::tree)
                tree(settings)
            }
        }
    }

    private fun createComponent(factory: HudComponentFactory): HudComponent? = runCatching {
        factory.createComponent()
    }.onFailure {
        logger.warn("Failed to create component ${factory.name}", it)
    }.getOrNull()

    private fun registerComponent(component: HudComponent) {
        val settings = requireNotNull(componentSettings)
        settings.tree(component)
        component.walkInit()
        settings.key?.let(component::walkKeyPath)
    }

    fun addComponent(sourceId: String): HudComponent? {
        val source = components.find { it.id.toString() == sourceId } ?: return null
        val factory = requireNotNull(componentFactories)[source.name] ?: return null

        if (factory.singleton && components.any { it.name == source.name && it.enabled }) {
            return null
        }

        val disabledComponent = components.find { it.name == source.name && !it.enabled }
        val component = disabledComponent
            ?: createComponent(factory)?.also(::registerComponent)
            ?: return null

        if (!factory.singleton && disabledComponent != null) {
            component.restore()
        }

        component.enabled = true
        return component
    }

    fun componentCatalog(): List<ComponentCatalogEntry> = requireNotNull(componentFactories).values
        .mapNotNull { factory ->
            val source = components.firstOrNull { it.name == factory.name } ?: return@mapNotNull null
            ComponentCatalogEntry(
                source.name,
                source.componentDescription,
                source.id.toString(),
                factory.singleton,
                !factory.singleton || components.none { it.name == factory.name && it.enabled },
            )
        }

    private inner class ComponentSettings : ValueGroup("Components") {
        override fun prepareDeserialize(jsonObject: JsonObject) {
            val existingCounts = Object2IntOpenHashMap<String>()
            components.forEach {
                existingCounts.addTo(it.name, 1)
            }

            for (storedComponent in jsonObject.getAsJsonArray("value")) {
                val name = storedComponent.asJsonObject["name"].asString
                val remaining = existingCounts.getOrDefault(name, 0)
                if (remaining > 0) {
                    existingCounts.put(name, remaining - 1)
                    continue
                }

                val factory = requireNotNull(componentFactories)[name] ?: continue
                if (factory.singleton) {
                    continue
                }
                createComponent(factory)?.let(::registerComponent)
            }
        }
    }

    data class ComponentCatalogEntry(
        val name: String,
        val description: String,
        val id: String,
        val singleton: Boolean,
        val canAdd: Boolean,
    )

    private suspend fun loadFonts() = withContext(Dispatchers.IO) {
        for (font in metadata.fonts) {
            launch {
                try {
                    val responseBody = service.font(font)
                    if (FontManager.queueFontFromBuffer(responseBody)) {
                        logger.info("Loaded font $font for theme ${metadata.name}")
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    logger.warn("Failed to load font $font for theme ${metadata.name}", e)
                }
            }
        }
    }

    /** The files of [ThemeMetadata.sounds] by name, registered by [ThemeSounds]. */
    var sounds: Map<String, ByteArray> = emptyMap()
        private set

    private suspend fun loadSounds() {
        sounds = buildMap {
            for (name in metadata.sounds.orEmpty()) {
                if (ThemeSounds.soundId(metadata.id, name) == null) {
                    logger.warn("Sound $name of theme ${metadata.name} has no valid id")
                    continue
                }

                try {
                    put(name, service.sound(name).readByteArray())
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    logger.warn("Failed to load sound $name for theme ${metadata.name}", e)
                }
            }
        }
    }

    /**
     * Reads a file of the theme by its path relative to the theme root.
     */
    suspend fun readFile(path: String): ByteArray = service.file(path).readByteArray()

    private suspend fun loadAll() = apply {
        loadMetadata()
        loadComponents()
        loadFonts()
        loadSounds()
    }

    var backgroundShader: ThemeBackground? = null
        private set
    @Volatile
    private var retired = false
    private val shaderMutex = Mutex()
    var backgroundImage: ThemeBackground? = null
        private set
    private val imageMutex = Mutex()

    suspend fun compileShader(): Boolean = shaderMutex.withLock {
        if (retired) return false
        if (backgroundShader != null) {
            return true
        }

        // todo: allow multiple backgrounds later on
        val background = metadata.backgrounds.firstOrNull() ?: return false
        if ("frag" !in background.types) {
            // not supported
            return false
        }

        val fragmentShader = runCatching {
            service.shader(background.name.lowercase(Locale.US))
        }.handleUnrecoverable().getOrNull() ?: return false

        withContext(Dispatchers.Main) {
            backgroundShader = ThemeBackground.Shader.build(
                metadata,
                background,
                fragmentShader,
            ).also {
                it.reload().await()
            }
        }

        logger.info("Compiled shader background for theme ${metadata.name}")
        return true
    }

    suspend fun loadBackgroundImage(): Boolean = imageMutex.withLock {
        if (retired) return false
        if (backgroundImage != null) {
            return true
        }

        // todo: allow multiple backgrounds later on
        val background = metadata.backgrounds.firstOrNull() ?: return false
        if ("png" !in background.types) {
            // not supported
            return false
        }

        val image = runCatching {
            service.background(background.name)
        }.handleUnrecoverable().getOrNull() ?: return false

        withContext(Dispatchers.Main) {
            backgroundImage = ThemeBackground.Image(metadata, image).also {
                it.reload().await()
            }
        }
        logger.info("Loaded background image for theme ${metadata.name}")
        return true
    }

    /**
     * Get the URL to the given page name in the theme.
     */
    fun getUrl(name: String? = null, markAsStatic: Boolean = false): String {
        val baseUrlWithFragment = "$baseUrl/?${AuthConfig.AUTH_CODE_PARAM}=" +
            "${ClientInteropServer.AUTH_CODE}#/${name.orEmpty()}"
        val params = buildList {
            if (origin.external) add("port=${ClientInteropServer.port}")
            if (markAsStatic) add("static")
        }.joinToString("&")

        return if (params.isNotEmpty()) "$baseUrlWithFragment?$params" else baseUrlWithFragment
    }

    fun isSupported(name: String?) = isScreenSupported(name) || isOverlaySupported(name)

    fun isScreenSupported(name: String?) = name != null && metadata.screens.contains(name)

    fun isOverlaySupported(name: String?) = name != null && metadata.overlays.contains(name)

    override fun children() = listOfNotNull(backgroundShader, backgroundImage)

    override fun onFinished(futures: List<*>) {
        logger.info("Reloaded theme '${metadata.name}'.")
    }

    /** Wait for in-flight background loads and previously submitted draws before freeing textures. */
    internal fun retire() {
        retired = true
        renderScope.launch {
            shaderMutex.withLock {
                imageMutex.withLock {
                    RenderSystem.queueFencedTask { close() }
                }
            }
        }
    }

    override fun close() {
        backgroundShader?.close()
        backgroundImage?.close()
        componentSettings?.inner?.filterIsInstance<HudComponent>()?.forEach(EventManager::unregisterEventHandler)
    }

    override fun toString() = "Theme(name=${metadata.name}, origin=${origin.tag}, url=$baseUrl)"

    companion {

        private val logger = clientLogger("Theme")

        suspend fun load(url: String) = Theme(Origin.REMOTE, url).loadAll()

        suspend fun load(origin: Origin, file: File) = Theme(
            origin,
            url = "${ClientInteropServer.url}/${origin.tag}/${file.invariantSeparatorsPath}/",
            folder = when (origin) {
                Origin.LOCAL -> ThemeManager.themesFolder.resolve(file)
                Origin.MARKETPLACE -> MarketplaceManager.marketplaceRoot.resolve(file)
                else -> null
            },
        ).loadAll()
    }

}
