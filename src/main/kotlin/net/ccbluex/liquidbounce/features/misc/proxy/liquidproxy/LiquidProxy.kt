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
package net.ccbluex.liquidbounce.features.misc.proxy.liquidproxy

import kotlinx.coroutines.delay
import kotlinx.coroutines.future.await
import kotlinx.coroutines.future.future
import kotlinx.coroutines.withTimeoutOrNull
import net.ccbluex.liquidbounce.api.core.ioScope
import net.ccbluex.liquidbounce.api.models.auth.ClientAccount
import net.ccbluex.liquidbounce.event.EventListener
import net.ccbluex.liquidbounce.event.events.UserLoggedInEvent
import net.ccbluex.liquidbounce.event.events.UserLoggedOutEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.cosmetic.ClientAccountManager
import net.ccbluex.liquidbounce.features.misc.proxy.Proxy
import net.ccbluex.liquidbounce.features.misc.proxy.ProxyManager
import net.ccbluex.liquidbounce.lang.translation
import net.ccbluex.liquidproxy.api.Account
import net.ccbluex.liquidproxy.api.ApiException
import net.ccbluex.liquidproxy.api.Entitlement
import net.ccbluex.liquidproxy.api.Location
import net.ccbluex.liquidproxy.api.LiquidProxyApi
import net.ccbluex.liquidproxy.api.Network
import net.ccbluex.liquidproxy.api.Session
import net.ccbluex.liquidproxy.api.StickyExit
import net.ccbluex.liquidproxy.mod.Settings
import java.util.UUID
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import net.ccbluex.liquidproxy.mod.LiquidProxy as Core

internal object LiquidProxy : EventListener {

    private val SMART = Network("smart", "Smart", emptyList(), 0, 0)

    private val core
        get() = Core.get()

    private val clientAccount = Account {
        ioScope.future {
            (account ?: throw LiquidProxyException("liquidbounce.liquidproxy.error.notLoggedIn"))
                .takeSession().accessToken.value
        }
    }

    val account
        get() = ClientAccountManager.clientAccount.takeIf { it != ClientAccount.EMPTY_ACCOUNT }

    val location: String?
        get() = core.settings().exit()

    val connected: String?
        get() = location.takeIf { core.settings().enabled() }

    val network: String
        get() = core.networks().find { it.usernameSuffix() == core.settings().network() }?.code() ?: SMART.code()

    val pings
        get() = core.pings()

    init {
        core.update { settings ->
            settings
                .withEnabled(settings.enabled() && settings.deviceId() != null)
                .withButton(Settings.Place.HIDDEN)
                .withBadges(false)
                .withOverlay(false)
                .withUpdateCheck(false)
        }
    }

    val api: LiquidProxyApi
        get() {
            if (account == null) {
                throw LiquidProxyException("liquidbounce.liquidproxy.error.notLoggedIn")
            }
            if (!core.hasAccount()) {
                core.signIn(clientAccount)
            }
            return core.api()
        }

    suspend fun entitlement(): Entitlement? = try {
        api.entitlement().await()
    } catch (e: ApiException) {
        if (e.status() != 404) {
            throw e
        }
        null
    }

    private suspend fun activeEntitlement() = entitlement()?.takeIf { it.isActive }
        ?: throw LiquidProxyException("liquidbounce.liquidproxy.error.inactive")

    fun networks(entitlement: Entitlement) =
        listOf(SMART) + entitlement.networks().mapNotNull { code -> core.networks().find { it.code() == code } }

    fun locations(): List<Location> {
        core.refresh()
        return core.locations().filter { !it.hopOnly() }
    }

    suspend fun connect(code: String): Location {
        val location = locations().find { it.code() == code }
            ?: throw LiquidProxyException("liquidbounce.liquidproxy.error.unknownLocation")
        activeEntitlement()
        ProxyManager.proxy = Proxy.NONE
        core.update { it.withExit(code).withEnabled(true) }
        return location
    }

    fun disconnect(): Boolean {
        if (!core.settings().enabled()) {
            return false
        }
        core.update { it.withEnabled(false) }
        return true
    }

    suspend fun configure(network: String) {
        val chosen = networks(activeEntitlement()).find { it.code() == network }
            ?: throw LiquidProxyException("liquidbounce.liquidproxy.error.network")
        core.update { it.withNetwork(chosen.usernameSuffix()) }
    }

    suspend fun end(id: UUID) {
        api.closeConnection(id).await()
        withTimeoutOrNull(5.seconds) {
            while (api.session(id).await().connected()) {
                delay(500.milliseconds)
            }
        }
    }

    suspend fun changeIp(id: UUID): Session {
        val session = api.session(id).await()
        val stickyExit = api.stickyExits().await().find { it.matches(session) }
            ?: throw LiquidProxyException("liquidbounce.liquidproxy.error.noSavedIp")
        api.releaseStickyExit(stickyExit).await()
        return session
    }

    @Suppress("unused")
    private val loginHandler = handler<UserLoggedInEvent> {
        core.signIn(clientAccount)
    }

    @Suppress("unused")
    private val logoutHandler = handler<UserLoggedOutEvent> {
        disconnect()
        core.signOut()
    }

}

internal val Entitlement.isActive
    get() = state() == "active" || state() == "rate_limited"

internal val Entitlement.isExpired
    get() = state() == "expired"

internal fun StickyExit.matches(session: Session) = key() == session.stickyKey() &&
    service() == session.service() && locationCode() == session.locationCode() && hostKey() == session.hostKey()

internal class LiquidProxyException(translationKey: String) : Exception(translation(translationKey).string)
