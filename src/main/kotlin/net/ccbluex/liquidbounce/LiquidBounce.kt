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
package net.ccbluex.liquidbounce

import net.ccbluex.liquidbounce.features.module.modules.combat.automace.AutoMaceFlightModels
import com.mojang.blaze3d.systems.RenderSystem
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.InternalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.future.future
import kotlinx.coroutines.internal.isMissing
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import net.ccbluex.agent.v26_3.defineGameTypes
import net.ccbluex.liquidbounce.api.core.ApiConfig
import net.ccbluex.liquidbounce.api.core.HttpClient
import net.ccbluex.liquidbounce.api.core.httpException
import net.ccbluex.liquidbounce.api.core.ioScope
import net.ccbluex.liquidbounce.api.core.renderScope
import net.ccbluex.liquidbounce.api.models.auth.ClientAccount
import net.ccbluex.liquidbounce.api.services.auth.isInvalidGrant
import net.ccbluex.liquidbounce.api.services.client.ClientUpdate
import net.ccbluex.liquidbounce.api.thirdparty.IpInfoApi
import net.ccbluex.liquidbounce.config.ConfigSystem
import net.ccbluex.liquidbounce.config.types.Config
import net.ccbluex.liquidbounce.deeplearn.DeepLearningEngine
import net.ccbluex.liquidbounce.deeplearn.ModelManager
import net.ccbluex.liquidbounce.event.EventListener
import net.ccbluex.liquidbounce.event.EventManager
import net.ccbluex.liquidbounce.event.events.ClientShutdownEvent
import net.ccbluex.liquidbounce.event.events.ClientStartEvent
import net.ccbluex.liquidbounce.event.events.ScreenEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.account.AccountManager
import net.ccbluex.liquidbounce.features.addon.AddonInstaller
import net.ccbluex.liquidbounce.features.addon.AddonManager
import net.ccbluex.liquidbounce.features.blink.BlinkManager
import net.ccbluex.liquidbounce.features.command.CommandManager
import net.ccbluex.liquidbounce.features.cosmetic.ClientAccountManager
import net.ccbluex.liquidbounce.features.cosmetic.CosmeticService
import net.ccbluex.liquidbounce.features.global.GlobalManager
import net.ccbluex.liquidbounce.features.marketplace.MarketplaceItems
import net.ccbluex.liquidbounce.features.marketplace.MarketplaceManager
import net.ccbluex.liquidbounce.features.marketplace.SubscribedItem
import net.ccbluex.liquidbounce.features.marketplace.autoconfig.ConfigTracker
import net.ccbluex.liquidbounce.features.marketplace.autoconfig.MarketplaceConfigs
import net.ccbluex.liquidbounce.features.misc.FriendManager
import net.ccbluex.liquidbounce.features.misc.SelfDestruct
import net.ccbluex.liquidbounce.features.misc.proxy.ProxyManager
import net.ccbluex.liquidbounce.features.module.ModuleManager
import net.ccbluex.liquidbounce.features.spoofer.SpooferManager
import net.ccbluex.liquidbounce.integration.backend.BrowserBackendManager
import net.ccbluex.liquidbounce.integration.backend.BrowserSelectionScreen
import net.ccbluex.liquidbounce.integration.interop.ClientInteropServer
import net.ccbluex.liquidbounce.integration.interop.protocol.rest.v1.game.ActiveServerList
import net.ccbluex.liquidbounce.integration.screen.ScreenManager
import net.ccbluex.liquidbounce.integration.task.TaskManager
import net.ccbluex.liquidbounce.integration.task.TaskProgressScreen
import net.ccbluex.liquidbounce.integration.theme.ThemeManager
import net.ccbluex.liquidbounce.lang.LanguageManager
import net.ccbluex.liquidbounce.lang.translation
import net.ccbluex.liquidbounce.render.FontManager
import net.ccbluex.liquidbounce.render.HAS_AMD_VEGA_APU
import net.ccbluex.liquidbounce.render.atlas.EntityImageAtlas
import net.ccbluex.liquidbounce.render.atlas.ItemImageAtlas
import net.ccbluex.liquidbounce.render.engine.BlurEffectRenderer
import net.ccbluex.liquidbounce.render.gui.ItemStackListRenderer
import net.ccbluex.liquidbounce.render.gui.indicator.IndicatorRenderer
import net.ccbluex.liquidbounce.render.splash.Splash
import net.ccbluex.liquidbounce.utils.aiming.PostRotationExecutor
import net.ccbluex.liquidbounce.utils.aiming.RotationManager
import net.ccbluex.liquidbounce.utils.block.ChunkScanner
import net.ccbluex.liquidbounce.utils.client.GitInfo
import net.ccbluex.liquidbounce.utils.client.InteractionTracker
import net.ccbluex.liquidbounce.utils.client.KillDeathTracker
import net.ccbluex.liquidbounce.utils.client.PlayerStatisticsTracker
import net.ccbluex.liquidbounce.utils.client.ServerObserver
import net.ccbluex.liquidbounce.utils.client.Timer
import net.ccbluex.liquidbounce.utils.client.clientIdentifier
import net.ccbluex.liquidbounce.utils.client.error.ErrorHandler
import net.ccbluex.liquidbounce.utils.client.error.ErrorScreen
import net.ccbluex.liquidbounce.utils.client.mc
import net.ccbluex.liquidbounce.utils.combat.CombatManager
import net.ccbluex.liquidbounce.utils.combat.TotemPopTracker
import net.ccbluex.liquidbounce.utils.entity.RenderedEntities
import net.ccbluex.liquidbounce.utils.input.InputTracker
import net.ccbluex.liquidbounce.utils.inventory.EnderChestInventoryTracker
import net.ccbluex.liquidbounce.utils.inventory.InventoryManager
import net.ccbluex.liquidbounce.utils.io.readText
import net.ccbluex.liquidbounce.utils.kotlin.EventPriorityConvention.FIRST_PRIORITY
import net.ccbluex.liquidbounce.utils.kotlin.EventPriorityConvention.READ_FINAL_STATE
import net.ccbluex.liquidbounce.utils.kotlin.Minecraft
import net.ccbluex.liquidbounce.utils.navigation.teleport.TeleportManager
import net.ccbluex.liquidbounce.utils.network.LocalPlayerFallDamageTracker
import net.ccbluex.liquidbounce.utils.network.PositionPacketSeparator
import net.minecraft.client.gui.screens.TitleScreen
import net.minecraft.resources.Identifier
import net.minecraft.server.packs.resources.PreparableReloadListener
import net.minecraft.server.packs.resources.ReloadableResourceManager
import java.io.InputStream
import java.util.concurrent.CancellationException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executor
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTime
import net.minecraft.util.Unit as MinecraftUnit

/**
 * LiquidBounce
 *
 * A free mixin-based injection hacked-client for Minecraft using FabricMC.
 *
 * @author kawaiinekololis (@team CCBlueX)
 */
@Suppress("TooManyFunctions")
object LiquidBounce : EventListener {

    /**
     * CLIENT INFORMATION
     *
     * WARNING: Please read the GNU General Public License
     */
    const val CLIENT_NAME = "LiquidBounce"
    const val CLIENT_AUTHOR = "CCBlueX"

    private object Client : Config("Client") {
        val version = text("Version", GitInfo.version())
            .immutable()
        val commit = text("Commit", GitInfo.get("git.commit.id.abbrev")?.let { "git-$it" } ?: "unknown")
            .immutable()
        val branch = text("Branch", GitInfo.branch())
            .immutable()

        init {
            ConfigSystem.root(this)

            version.onChange { previousVersion ->
                runCatching {
                    ConfigSystem.backup("automatic_${previousVersion}-${version.inner}")
                }.onFailure {
                    logger.error("Unable to create backup", it)
                }

                previousVersion
            }
        }
    }

    val clientVersion by Client.version
    val clientCommit by Client.commit
    val clientBranch by Client.branch

    /**
     * Defines if the client is in development mode.
     * This will enable update checking on commit time instead of semantic versioning.
     *
     * TODO: Replace this approach with full semantic versioning.
     */
    const val IN_DEVELOPMENT = true

    /**
     * Client logger to print out console messages
     */
    val logger get() = net.ccbluex.liquidbounce.utils.client.logger

    var taskManager: TaskManager? = null

    var isInitialized = false
        private set

    var hasStartedLate = false
        internal set

    /**
     * Creates an [net.minecraft.resources.Identifier] starts with [CLIENT_NAME].
     *
     * Warning: Use [clientIdentifier] to prevent silent `<clinit>` invocation
     */
    @JvmStatic
    fun identifier(path: String): Identifier = clientIdentifier(path)

    /**
     * Gets client resource.
     *
     * @param path prefix `/resources/liquidbounce/`
     * @throws IllegalArgumentException if the resource is not found
     */
    @JvmStatic
    fun resource(path: String): InputStream =
        LiquidBounce::class.java.getResourceAsStream("/resources/liquidbounce/$path")
            ?: throw IllegalArgumentException("Resource $path not found")

    /**
     * Gets client resource as string.
     *
     * @param path prefix `/resources/liquidbounce/`
     * @throws IllegalArgumentException if the resource is not found
     */
    @JvmStatic
    fun resourceToString(path: String): String =
        resource(path).use { it.readText() }

    private var initialization: CompletableFuture<Void?>? = null

    /**
     * Initializes the client, called when
     * we reached the last stage of the splash screen.
     *
     * The thread should be the main render thread.
     */
    @OptIn(InternalCoroutinesApi::class)
    internal fun enable(
        workerDispatcher: CoroutineDispatcher,
        renderThreadDispatcher: CoroutineDispatcher,
    ): CompletableFuture<Void?> = initialization ?: CoroutineScope(
        renderThreadDispatcher + CoroutineName("$CLIENT_NAME Initializer")
    ).future<Void?> {
        if (isInitialized) {
            return@future null
        }

        // Ensure we are on the render thread
        RenderSystem.assertOnRenderThread()
        check(!Dispatchers.Main.isMissing())

        // Initialize managers and features
        Client
        loadManagers(renderThreadDispatcher)
        registerFeatures()
        loadResources(workerDispatcher)
        startGui(renderThreadDispatcher)

        // Register shutdown hook in case [ClientShutdownEvent] is not called
        Runtime.getRuntime().addShutdownHook(Thread(::disable))

        // Check for AMD Vega iGPU
        if (HAS_AMD_VEGA_APU) {
            logger.info("AMD Vega iGPU detected, enabling different line smooth handling. " +
                "If you believe this is a mistake, please create an issue at " +
                "https://github.com/CCBlueX/LiquidBounce/issues.")
        }

        // Do backup before loading configs
        if (!ConfigSystem.isFirstLaunch && !Client.jsonFile.exists()) {
            runCatching {
                ConfigSystem.backup("automatic_${Client.version.inner}")
            }.onFailure {
                logger.error("Unable to create backup", it)
            }
        }

        // Load all configurations
        ConfigSystem.loadAll()
        AddonManager.notifyStarted()

        isInitialized = true
        logger.info("$CLIENT_NAME has been successfully initialized.")
        null
    }.also {
        initialization = it
    }.exceptionally { throwable ->
        if (throwable is CancellationException) {
            return@exceptionally null
        }
        ErrorHandler.fatal(throwable, additionalMessage = "$CLIENT_NAME initializer")
    }

    /**
     * Initializes managers for Event Listener registration.
     */
    private suspend fun loadManagers(
        renderThreadDispatcher: CoroutineDispatcher,
    ) = withContext(renderThreadDispatcher) {
        // Config
        ConfigSystem

        // Utility
        RenderedEntities
        ChunkScanner
        InputTracker

        // Feature managers
        ModuleManager
        CommandManager
        ProxyManager
        AccountManager

        // Utility managers
        RotationManager
        BlinkManager
        Timer
        LocalPlayerFallDamageTracker
        PositionPacketSeparator
        TeleportManager
        InteractionTracker
        CombatManager
        TotemPopTracker
        FriendManager
        InventoryManager
        EnderChestInventoryTracker
        ActiveServerList
        ConfigSystem.root(ClientAccountManager)
        ConfigSystem.root(SpooferManager)
        ConfigSystem.root(GlobalManager)
        ConfigSystem.root(MarketplaceManager)
        ConfigSystem.root(ConfigTracker)
        PostRotationExecutor
        ServerObserver
        KillDeathTracker
        PlayerStatisticsTracker
        ItemImageAtlas
        EntityImageAtlas
        ItemStackListRenderer
        IndicatorRenderer

        AddonManager.discover()
    }

    /**
     * Initializes in-built and add-on features.
     */
    private fun registerFeatures() {
        // Register commands and modules
        CommandManager.registerInbuilt()
        ModuleManager.registerInbuilt()

        AddonManager.registerCategories()
        AddonManager.initializeAddons()
    }

    /**
     * Simultaneously initializes resources
     * such as translations, cosmetics, player heads, configs and so on,
     * which do not rely on the main thread.
     */
    private suspend fun loadResources(
        dispatcher: CoroutineDispatcher,
    ) = withContext(dispatcher) {
        logger.info("Initializing API...")
        if (ApiConfig.isSkipping) {
            logger.warn("Environment variable 'LB_API_SKIP' is set to 'true'.")
        } else {
            // Lookup API config
            ApiConfig.config
        }

        if (!ApiConfig.isSkipping) {
            ioScope.requestApi()
        }

        supervisorScope {
            launch {
                // Load translations
                LanguageManager.loadDefault()
            }
            if (!ApiConfig.isSkipping) {
                launch {
                    MarketplaceManager.updateMissingAuthors()
                }
            }
            launch {
                restoreClientAccount()
            }
        }

        logger.info("API initialization done.")
    }

    private fun CoroutineScope.requestApi() {
        launch {
            val update = withTimeoutOrNull(8.seconds) { ClientUpdate.update.await() } ?: return@launch
            logger.info("[Update] Update available: $clientVersion -> ${update.lbVersion}")
        }
        launch {
            // Load cosmetics
            CosmeticService.refreshCarriers(force = true)
        }
        launch {
            MarketplaceConfigs.refresh()
        }
        launch {
            MarketplaceItems.refresh()
        }
        launch {
            IpInfoApi.original
        }
    }

    private suspend fun restoreClientAccount() {
        ConfigSystem.load(ClientAccountManager)
        if (ClientAccount.ENV_ACCOUNT != null) {
            ClientAccountManager.clientAccount = ClientAccount.ENV_ACCOUNT
        }

        if (ClientAccountManager.clientAccount != ClientAccount.EMPTY_ACCOUNT && !ApiConfig.isSkipping) {
            runCatching {
                ClientAccountManager.clientAccount.renew()
            }.onFailure {
                logger.error("Failed to renew client account token.", it)
                if (it.httpException?.isInvalidGrant == true) {
                    ClientAccountManager.clientAccount = ClientAccount.EMPTY_ACCOUNT
                    ConfigSystem.store(ClientAccountManager)
                }
            }.onSuccess {
                logger.info("Successfully renewed client account token.")
            }
        }
        ClientAccountManager.restored.complete(Unit)
    }

    /**
     * Prepares the GUI stage of the client.
     * This will load [ThemeManager], as well as the [BrowserBackendManager] and [ClientInteropServer].
     */
    private suspend fun startGui(
        dispatcher: CoroutineDispatcher
    ) = withContext(dispatcher) {
        RenderSystem.assertOnRenderThread()

        BrowserBackendManager.init()
        ClientInteropServer.start()

        // Preload marketplace items
        ConfigSystem.load(MarketplaceManager)
        MarketplaceManager.subscribedItems.forEach(SubscribedItem::restoreRetired)
        AddonInstaller.stageSubscribedAddons()
        MarketplaceManager.reloadHandlers()

        if (!ClientInteropServer.isSkipping) {
            ThemeManager.init()
            ConfigSystem.load(ThemeManager)
            ThemeManager.load()
        }

        BlurEffectRenderer
        ScreenManager

        // Holds the chosen browser backend
        ConfigSystem.load(GlobalManager)

        val glyphManager = FontManager.prepareGlyphManager()

        taskManager = TaskManager(ioScope).apply {
            // Either immediately starts browser or spawns a task to request browser dependencies,
            // and then starts the browser through render thread.
            BrowserBackendManager.makeDependenciesAvailable(this)

            if (DeepLearningEngine.isSkipping) {
                logger.warn("Environment variable 'LB_DEEPLEARNING_SKIP' is set to 'true'.")
            } else {
                // Initialize deep learning engine as task, because we cannot know if DJL will request
                // resources from the internet.
                launch("Deep Learning") { task ->
                    runCatching {
                        DeepLearningEngine.init(task)
                        ModelManager.load()
                        DeepLearningEngine.markInitialized()
                        AutoMaceFlightModels.preload()
                    }.onFailure { exception ->
                        task.subTasks.clear()
                        DeepLearningEngine.markUnavailable()

                        // LiquidBounce can still run without deep learning,
                        // and we don't want to crash the client if it fails.
                        logger.info("Failed to initialize deep learning.", exception)
                    }
                }
            }

            if (!ApiConfig.isSkipping) {
                launch("Marketplace") { task ->
                    runCatching {
                        MarketplaceManager.updateAll(task)
                    }.onFailure { exception ->
                        logger.error("Failed to update marketplace items.", exception)
                    }

                    task.isCompleted = true
                }
            }
        }

        // Prepare glyph manager
        val duration = measureTime {
            FontManager.createGlyphManager(glyphManager)
        }
        logger.info("Completed loading fonts in ${duration.inWholeMilliseconds} ms.")
        logger.info("Fonts: [ ${FontManager.fontFaces.keys.joinToString()} ]")
    }

    private var hasInit = false

    private var initFailure: Throwable? = null

    fun init() {
        if (hasInit) {
            initFailure?.let { throw it }
            return
        }
        hasInit = true
        hasStartedLate = mc.isGameLoadFinished
        try {
            runCatching(::register).onFailure {
                ErrorHandler.fatal(it, additionalMessage = "Client start")
            }
            if (hasStartedLate) {
                mc.resizeGui()
                val initialization = enable(Dispatchers.Default, Dispatchers.Minecraft.immediate)
                initialization.getNow(null)
                initialization.thenRunAsync({
                    if (isInitialized) {
                        mc.reloadResourcePacks()
                    }
                }, mc)
            }
        } catch (e: Throwable) {
            initFailure = e
            runCatching { EventManager.callEvent(ClientShutdownEvent) }.onFailure(e::addSuppressed)
            throw e
        }
    }

    private fun register() {
        logger.info("Launching $CLIENT_NAME v$clientVersion by $CLIENT_AUTHOR")
        // Print client information
        logger.info("Client Version: $clientVersion ($clientCommit)")
        logger.info("Client Branch: $clientBranch")
        logger.info("Operating System: ${System.getProperty("os.name")} (${System.getProperty("os.version")})")
        logger.info("Java Version: ${System.getProperty("java.version")}")
        logger.info("Screen Resolution: ${mc.window.screenWidth}x${mc.window.screenHeight}")
        logger.info("Refresh Rate: ${mc.window.activeVideoMode?.refreshRate} Hz")

        // Initialize event manager
        EventManager

        // Minecraft Agent's blocks and items, from the frozen registries
        defineGameTypes()

        // Register resource reloader
        val resourceManager = mc.resourceManager
        if (resourceManager is ReloadableResourceManager) {
            resourceManager.registerReloadListener(ClientResourceReloader)
            resourceManager.registerReloadListener(ThemeManager.reloader)
        } else {
            logger.warn("Failed to register resource reloader!")

            // Run resource reloader directly as fallback
            enable(
                workerDispatcher = Dispatchers.Default,
                renderThreadDispatcher = Dispatchers.Main,
            ).thenCompose {
                ThemeManager.reloader.reload()
            }
        }
    }

    private var isDisabled = false

    /**
     * Shuts down the client. This will save all configurations and stop all running tasks.
     */
    fun disable() {
        if (isDisabled) {
            return
        }
        isDisabled = true
        initialization?.cancel(true)
        val keepsRunning = mc.isRunning && RenderSystem.isOnRenderThread()
        if (keepsRunning) {
            ErrorScreen.dismiss()
        }

        if (isInitialized) {
            isInitialized = false
            logger.info("Shutting down client...")

            // Unregister all event listener and stop all running tasks
            ChunkScanner.stopThread()
            if (RenderSystem.isOnRenderThread()) {
                FontManager.closeGlyphManager()
            }
            EventManager.unregisterAll()

            AddonManager.notifyStopping()

            // Save all configurations
            ConfigSystem.storeAll()

            // Shutdown browser
            BrowserBackendManager.stop()

            // Shutdown HTTP server
            runBlocking {
                ClientInteropServer.stop()
            }
        }

        if (keepsRunning) {
            leaveGame()
        }
    }

    private fun leaveGame() {
        SelfDestruct.isDestructed = true
        val classLoader = javaClass.classLoader
        if (mc.gui.overlay()?.javaClass?.classLoader == classLoader) {
            mc.gui.setOverlay(null)
        }
        SelfDestruct.restoreVanilla()
        if (mc.gui.screen()?.javaClass?.classLoader == classLoader) {
            mc.gui.setScreen(if (mc.level == null) TitleScreen() else null)
        }
        Splash.release()
        SelfDestruct.removeTraces()
        SelfDestruct.disableModules()

        (mc.resourceManager as? ReloadableResourceManager)?.listeners?.removeIf {
            it.javaClass.classLoader == classLoader
        }
        ioScope.cancel()
        renderScope.cancel()
        HttpClient.shutdown()
    }

    /**
     * Should be executed to start the client.
     */
    @Suppress("unused")
    private val startHandler = handler<ClientStartEvent> {
        init()
    }

    @Suppress("unused")
    private val screenHandler = handler<ScreenEvent>(priority = FIRST_PRIORITY) { event ->
        val taskManager = taskManager ?: return@handler

        val selection = BrowserBackendManager.pendingSelection
        if (selection != null && !selection.isCompleted) {
            if (event.screen !is BrowserSelectionScreen) {
                event.cancelEvent()
                mc.gui.setScreen(BrowserSelectionScreen(BrowserBackendManager.selectableBackends, selection))
            }
            return@handler
        }

        if (!taskManager.isCompleted && event.screen !is TaskProgressScreen) {
            event.cancelEvent()
            mc.gui.setScreen(TaskProgressScreen(translation("liquidbounce.splash.loadingLibraries"), taskManager))
        }
    }

    /**
     * Resource reloader which is executed on client start and reload.
     * This is used to run async tasks without blocking the main thread.
     *
     * For now this is only used to check for updates and request additional information from the internet.
     *
     * @see net.fabricmc.fabric.api.resource.v1.reloader.SimpleReloadListener
     * @see PreparableReloadListener
     */
    private object ClientResourceReloader : PreparableReloadListener {
        override fun reload(
            store: PreparableReloadListener.SharedState,
            prepareExecutor: Executor,
            synchronizer: PreparableReloadListener.PreparationBarrier,
            applyExecutor: Executor
        ): CompletableFuture<Void> {
            return synchronizer.wait(MinecraftUnit.INSTANCE)
                .thenCompose {
                    val prepareDispatcher = prepareExecutor.asCoroutineDispatcher()
                    val applyDispatcher = applyExecutor.asCoroutineDispatcher()
                    enable(
                        workerDispatcher = prepareDispatcher,
                        renderThreadDispatcher = applyDispatcher,
                    )
                }
        }

        override fun getName() = CLIENT_NAME
    }

    /**
     * Should be executed to stop the client.
     */
    @Suppress("unused")
    private val shutdownHandler = handler<ClientShutdownEvent>(priority = READ_FINAL_STATE) {
        disable()
    }

}

fun initInRunningGame() {
    if (mc.isGameLoadFinished) {
        LiquidBounce.init()
    }
}
