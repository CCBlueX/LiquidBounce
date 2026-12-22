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

package net.ccbluex.liquidbounce.features.account

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.ccbluex.liquidbounce.api.core.ioScope
import net.ccbluex.liquidbounce.config.ConfigSystem
import net.ccbluex.liquidbounce.config.types.Config
import net.ccbluex.liquidbounce.config.types.ValueType
import net.ccbluex.liquidbounce.event.EventListener
import net.ccbluex.liquidbounce.event.EventManager
import net.ccbluex.liquidbounce.event.events.AccountManagerAdditionResultEvent
import net.ccbluex.liquidbounce.event.events.AccountManagerLoginResultEvent
import net.ccbluex.liquidbounce.event.events.AccountManagerRemovalResultEvent
import net.ccbluex.liquidbounce.event.events.SessionEvent
import net.ccbluex.liquidbounce.injection.mixins.realms.MixinRealmsAvailabilityAccessor
import net.ccbluex.liquidbounce.injection.mixins.realms.MixinRealmsClientAccessor
import net.ccbluex.liquidbounce.integration.backend.BrowserBackendManager
import net.ccbluex.liquidbounce.integration.screen.impl.MicrosoftLoginScreen
import net.ccbluex.liquidbounce.utils.client.logger
import net.ccbluex.liquidbounce.utils.client.mc
import net.ccbluex.liquidbounce.utils.client.with
import net.minecraft.client.multiplayer.ProfileKeyPairManager
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

@Suppress("TooManyFunctions")
object AccountManager : Config("Accounts"), EventListener {

    val accounts by list(name, mutableListOf<MinecraftAccount>(), ValueType.ACCOUNT)

    private var initialSession: SessionBundle

    private val loggingIn = AtomicBoolean(false)

    init {
        ConfigSystem.root(this)

        try {
            initialSession = SessionBundle(mc.user, mc.services.sessionService, mc.profileKeyPairManager)
            logger.info("Initial session saved: ${mc.user.name} (${mc.user.profileId})")
        } catch (e: Exception) {
            logger.error("Failed to save initial session", e)
            initialSession = SessionBundle(mc.user, null, ProfileKeyPairManager.EMPTY_KEY_MANAGER)
        }
    }

    suspend fun loginAccount(id: Int) {
        if (!loggingIn.compareAndSet(false, true)) {
            EventManager.callEvent(AccountManagerLoginResultEvent(error = "Logging in already started!"))
            return
        }

        try {
            val account = withContext(Dispatchers.Main) { accounts.getOrNull(id) } ?: run {
                EventManager.callEvent(AccountManagerLoginResultEvent(error = "Account not found!"))
                return
            }

            loginDirectAccount(account)
        } finally {
            loggingIn.set(false)
        }
    }

    suspend fun loginDirectAccount(account: MinecraftAccount) = try {
        logger.info("Start logging in with username '${account.username}'")
        val wasRejected = account.isRejected
        val loginResult = withContext(Dispatchers.IO) { runCatching { account.login() } }

        withContext(Dispatchers.Main) {
            if (account.isRejected != wasRejected && account in accounts) {
                ConfigSystem.store(this@AccountManager)
            }
        }

        val (session, service) = loginResult.getOrThrow()

        // TheAltening tokens cannot be used with Mojang's profile-key API.
        val profileKeys = if (account.service == AccountService.THEALTENING) {
            ProfileKeyPairManager.EMPTY_KEY_MANAGER
        } else {
            withContext(Dispatchers.IO) {
                runCatching {
                    val userAuthenticationService = service.createUserApiService(session.accessToken)
                    ProfileKeyPairManager.create(userAuthenticationService, session, mc.gameDirectory.toPath())
                }.onFailure {
                    logger.error("Failed to create profile keys for ${session.name} due to ${it.message}")
                }.getOrDefault(ProfileKeyPairManager.EMPTY_KEY_MANAGER)
            }
        }

        withContext(Dispatchers.Main) {
            mc.user = session
            mc.services = mc.services.with(
                sessionService = account.createMinecraftSessionService(service),
                servicesKeySet = service.servicesKeySet,
                profileRepository = service.createProfileRepository(),
            )
            mc.profileKeyPairManager = profileKeys
            invalidateRealms()

            EventManager.callEvent(SessionEvent(session))
            EventManager.callEvent(AccountManagerLoginResultEvent(username = account.username))
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        logger.error("Failed to login into account", e)
        withContext(Dispatchers.Main) {
            EventManager.callEvent(AccountManagerLoginResultEvent(error = e.message ?: "Unknown error"))
        }
    }

    /**
     * Cannot join premium servers.
     */
    suspend fun newCrackedAccount(username: String, online: Boolean = false) {
        if (username.isEmpty()) {
            EventManager.callEvent(AccountManagerAdditionResultEvent(error = "Username is empty!"))
            return
        }

        if (username.length > 16) {
            EventManager.callEvent(AccountManagerAdditionResultEvent(error = "Username is too long!"))
            return
        }

        val account = withContext(Dispatchers.IO) {
            CrackedAccount(username, online).apply { refresh() }
        }

        withContext(Dispatchers.Main) {
            if (accounts.any { it.username.equals(username, true) }) {
                EventManager.callEvent(AccountManagerAdditionResultEvent(error = "Account already exists!"))
                return@withContext
            }

            accounts += account

            ConfigSystem.store(this@AccountManager)

            EventManager.callEvent(AccountManagerAdditionResultEvent(username = username))
        }
    }

    suspend fun loginCrackedAccount(username: String, online: Boolean = false) {
        if (username.isEmpty()) {
            EventManager.callEvent(AccountManagerAdditionResultEvent(error = "Username is empty!"))
            return
        }

        if (username.length > 16) {
            EventManager.callEvent(AccountManagerAdditionResultEvent(error = "Username is too long!"))
            return
        }

        val account = withContext(Dispatchers.IO) {
            CrackedAccount(username, online).apply { refresh() }
        }

        loginDirectAccount(account)
    }

    suspend fun loginSessionAccount(token: String) {
        loginDirectAccount(buildFromToken(token))
    }

    private suspend fun buildFromToken(token: String) = withContext(Dispatchers.IO) {
        if (token.startsWith("M.")) {
            MicrosoftAccount.buildFromRefreshToken(token)
        } else {
            SessionAccount.fromToken(token)
        }
    }

    /**
     * Re-triggering the device code flow while one is running re-shows this URL instead of asking
     * Microsoft for a new code.
     */
    private val activeDeviceCode = AtomicReference<CompletableDeferred<String>?>()

    /**
     * Guards the WebView and credentials flows only - the device code flow uses [activeDeviceCode].
     */
    private val microsoftLoginInProgress = AtomicBoolean(false)

    /**
     * Hands the verification URL to [url] as soon as it is known; the account itself is created
     * once the user signs in elsewhere, surfaced via [AccountManagerAdditionResultEvent].
     */
    fun newMicrosoftAccountViaDeviceCode(url: (String) -> Unit) {
        val request = activeDeviceCodeRequest()
        ioScope.launch(CoroutineName("microsoft-account-device-code")) { url(request.await()) }
    }

    private fun activeDeviceCodeRequest(): CompletableDeferred<String> {
        while (true) {
            activeDeviceCode.get()?.let { return it }

            val request = CompletableDeferred<String>()
            if (activeDeviceCode.compareAndSet(null, request)) {
                ioScope.launch(CoroutineName("microsoft-account-device-code")) { runDeviceCodeFlow(request) }
                return request
            }
        }
    }

    private suspend fun runDeviceCodeFlow(request: CompletableDeferred<String>) {
        try {
            runCatching {
                MicrosoftAccount.buildFromDeviceCode(onDeviceCode = { code ->
                    request.complete(code.directVerificationUri)
                })
            }.onSuccess {
                handleNewMicrosoftAccount(it)
            }.onFailure {
                logger.error("Failed to create new account", it)
                EventManager.callEvent(AccountManagerAdditionResultEvent(error = it.message ?: "Unknown error"))
            }
        } finally {
            activeDeviceCode.compareAndSet(request, null)
            request.cancel()
        }
    }

    /**
     * Runs asynchronously; the result is surfaced via [AccountManagerAdditionResultEvent].
     */
    fun newMicrosoftAccountViaWebView() {
        if (!microsoftLoginInProgress.compareAndSet(false, true)) {
            EventManager.callEvent(
                AccountManagerAdditionResultEvent(error = "A Microsoft sign-in is already in progress!")
            )
            return
        }

        // The login has to run in a browser we control, both to read the redirect back and to keep the
        // Microsoft session out of the client's cookie store.
        if (BrowserBackendManager.backend?.takeIf { it.isInitialized && it.supportsIncognito } == null) {
            microsoftLoginInProgress.set(false)
            EventManager.callEvent(
                AccountManagerAdditionResultEvent(error = "The browser is not available, use another sign-in method")
            )
            return
        }

        ioScope.launch(CoroutineName("microsoft-account-webview")) {
            runCatching {
                MicrosoftAccount.buildFromWebView(
                    onOpen = { service ->
                        val url = service.authenticationUrl.toString()
                        mc.execute {
                            mc.gui.setScreen(MicrosoftLoginScreen(url, service, mc.gui.screen()))
                        }
                    },
                    onClose = {
                        mc.execute { (mc.gui.screen() as? MicrosoftLoginScreen)?.onClose() }
                    },
                )
            }.onSuccess {
                handleNewMicrosoftAccount(it)
            }.onFailure {
                logger.error("Failed to create new account", it)
                EventManager.callEvent(AccountManagerAdditionResultEvent(error = it.message ?: "Unknown error"))
            }
        }.invokeOnCompletion { microsoftLoginInProgress.set(false) }
    }

    /**
     * Does not support accounts with two-factor authentication enabled. Runs asynchronously; the result is
     * surfaced via [AccountManagerAdditionResultEvent].
     */
    fun newMicrosoftAccountViaCredentials(email: String, password: String) {
        if (email.isEmpty() || password.isEmpty()) {
            EventManager.callEvent(AccountManagerAdditionResultEvent(error = "Email and password are required!"))
            return
        }

        if (!microsoftLoginInProgress.compareAndSet(false, true)) {
            EventManager.callEvent(
                AccountManagerAdditionResultEvent(error = "A Microsoft sign-in is already in progress!")
            )
            return
        }

        ioScope.launch(CoroutineName("microsoft-account-credentials")) {
            runCatching {
                MicrosoftAccount.buildFromCredentials(email, password)
            }.onSuccess {
                handleNewMicrosoftAccount(it)
            }.onFailure {
                logger.error("Failed to create new account", it)
                EventManager.callEvent(AccountManagerAdditionResultEvent(error = it.message ?: "Unknown error"))
            }
        }.invokeOnCompletion { microsoftLoginInProgress.set(false) }
    }

    fun newMicrosoftAccountViaCookieFile(path: Path) {
        if (!Files.isRegularFile(path)) {
            EventManager.callEvent(AccountManagerAdditionResultEvent(error = "Cookie file not found!"))
            return
        }

        val bytes = runCatching {
            if (Files.size(path) > MAX_COOKIE_FILE_BYTES) {
                error("Cookie file is too large!")
            }
            Files.readAllBytes(path)
        }.getOrElse {
            EventManager.callEvent(AccountManagerAdditionResultEvent(error = it.message ?: "Failed to read file"))
            return
        }
        newMicrosoftAccountViaCookies(path.fileName.toString(), bytes)
    }

    fun newMicrosoftAccountViaCookies(fileName: String, fileBytes: ByteArray) {
        if (fileBytes.size > MAX_COOKIE_FILE_BYTES) {
            EventManager.callEvent(AccountManagerAdditionResultEvent(error = "Cookie file is too large!"))
            return
        }

        if (!microsoftLoginInProgress.compareAndSet(false, true)) {
            EventManager.callEvent(
                AccountManagerAdditionResultEvent(error = "A Microsoft sign-in is already in progress!")
            )
            return
        }

        ioScope.launch(CoroutineName("microsoft-account-cookie")) {
            try {
                val entries = parseCookieFile(fileName, fileBytes).ifEmpty { error("No cookies found in file!") }
                importCookieEntries(entries)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.error("Failed to import cookie account", e)
                EventManager.callEvent(AccountManagerAdditionResultEvent(error = e.message ?: "Unknown error"))
            }
        }.invokeOnCompletion { microsoftLoginInProgress.set(false) }
    }

    private suspend fun importCookieEntries(entries: List<Pair<String, List<BrowserCookie>>>) {
        var succeeded = 0
        var lastError: String? = null

        for ((entryName, cookies) in entries) {
            runCatching {
                authenticateWithCookies(cookies)
            }.onSuccess { account ->
                succeeded++
                handleNewMicrosoftAccount(account)
            }.onFailure { error ->
                logger.error("Failed to sign in with cookie entry '$entryName'", error)
                lastError = error.message ?: "Unknown error"
            }
        }

        if (succeeded == 0) {
            EventManager.callEvent(AccountManagerAdditionResultEvent(error = lastError ?: "Cookie sign-in failed"))
        }
    }

    private suspend fun handleNewMicrosoftAccount(account: MinecraftAccount) = withContext(Dispatchers.Main) {
        val profile = account.profile
        if (profile == null) {
            logger.error("Failed to get profile")
            EventManager.callEvent(AccountManagerAdditionResultEvent(error = "Failed to get profile"))
            return@withContext
        }

        logger.info("Logged in as new account ${account.username}")

        val existingIndex = accounts.indexOfFirst {
            it.service == account.service && it.username == account.username
        }

        if (existingIndex != -1) {
            accounts[existingIndex] = account
        } else {
            accounts += account
        }

        ConfigSystem.store(this@AccountManager)

        EventManager.callEvent(AccountManagerAdditionResultEvent(username = profile.name))
    }

    suspend fun newAlteningAccount(accountToken: String) {
        try {
            val account = withContext(Dispatchers.IO) {
                AlteningAccount.fromToken(accountToken)
            }

            withContext(Dispatchers.Main) {
                val profile = account.profile

                if (profile == null) {
                    EventManager.callEvent(AccountManagerAdditionResultEvent(error = "Failed to get profile"))
                    return@withContext
                }

                accounts += account

                ConfigSystem.store(this@AccountManager)

                EventManager.callEvent(AccountManagerAdditionResultEvent(username = profile.name))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.error("Failed to login into altening account (for add-process)", e)
            EventManager.callEvent(AccountManagerAdditionResultEvent(error = e.message ?: "Unknown error"))
        }
    }

    suspend fun generateAlteningAccount(apiToken: String) {
        if (apiToken.isEmpty()) {
            EventManager.callEvent(AccountManagerAdditionResultEvent(error = "Altening API Token is empty!"))
            return
        }

        try {
            val account = withContext(Dispatchers.IO) { AlteningAccount.generateAccount(apiToken) }

            withContext(Dispatchers.Main) {
                val profile = account.profile

                if (profile == null) {
                    EventManager.callEvent(AccountManagerAdditionResultEvent(error = "Failed to get profile"))
                    return@withContext
                }

                accounts += account

                ConfigSystem.store(this@AccountManager)

                EventManager.callEvent(AccountManagerAdditionResultEvent(username = profile.name))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.error("Failed to generate altening account", e)
            EventManager.callEvent(AccountManagerAdditionResultEvent(error = e.message ?: "Unknown error"))
        }
    }

    suspend fun restoreInitial() = withContext(Dispatchers.Main) {
        val initialSession = initialSession
        mc.user = initialSession.session
        mc.services = mc.services.with(
            initialSession.sessionService ?: mc.services.sessionService
        )
        mc.profileKeyPairManager = initialSession.profileKeys
        invalidateRealms()

        EventManager.callEvent(SessionEvent(mc.user))
        EventManager.callEvent(AccountManagerLoginResultEvent(username = mc.user.name))
    }

    /**
     * Realms builds its client from the session that was active at the time, keeps it in a static field
     * and never compares it against the current one, and it never retries an availability check that
     * failed with an authentication error. Both caches have to be dropped by hand.
     */
    private fun invalidateRealms() {
        MixinRealmsClientAccessor.setRealmsClientInstance(null)
        MixinRealmsAvailabilityAccessor.setFuture(null)
    }

    suspend fun favoriteAccount(id: Int) = withContext(Dispatchers.Main) {
        val account = accounts.getOrNull(id) ?: error("Account not found!")
        account.favorite = true
        ConfigSystem.store(this@AccountManager)
    }

    suspend fun unfavoriteAccount(id: Int) = withContext(Dispatchers.Main) {
        val account = accounts.getOrNull(id) ?: error("Account not found!")
        account.favorite = false
        ConfigSystem.store(this@AccountManager)
    }

    suspend fun swapAccounts(index1: Int, index2: Int) = withContext(Dispatchers.Main) {
        val account1 = accounts.getOrNull(index1) ?: error("Account not found!")
        val account2 = accounts.getOrNull(index2) ?: error("Account not found!")
        accounts[index1] = account2
        accounts[index2] = account1
        ConfigSystem.store(this@AccountManager)
    }

    suspend fun orderAccounts(order: List<Int>) = withContext(Dispatchers.Main) {
        order.map { index -> accounts[index] }
            .forEachIndexed { index, serverInfo ->
                accounts[index] = serverInfo
            }

        ConfigSystem.store(this@AccountManager)
    }

    suspend fun removeAccount(id: Int): MinecraftAccount = withContext(Dispatchers.Main) {
        accounts.removeAt(id).also {
            ConfigSystem.store(this@AccountManager)
            EventManager.callEvent(AccountManagerRemovalResultEvent(it.username))
        }
    }

    suspend fun newSessionAccount(token: String) {
        if (token.isEmpty()) {
            EventManager.callEvent(AccountManagerAdditionResultEvent(error = "Token is empty!"))
            return
        }

        val account: MinecraftAccount = try {
            buildFromToken(token)
        } catch (e: CancellationException) {
            throw e
        } catch (exception: Exception) {
            EventManager.callEvent(AccountManagerAdditionResultEvent(error = exception.message ?: "Unknown error"))
            return
        }

        val profile = account.profile

        if (profile == null) {
            EventManager.callEvent(AccountManagerAdditionResultEvent(error = "Failed to get profile"))
            return
        }

        withContext(Dispatchers.Main) {
            if (accounts.any { it.username.equals(account.username, true) }) {
                EventManager.callEvent(AccountManagerAdditionResultEvent(error = "Account already exists!"))
                return@withContext
            }

            accounts += account
            ConfigSystem.store(this@AccountManager)
            EventManager.callEvent(AccountManagerAdditionResultEvent(username = profile.name))
        }
    }

}
