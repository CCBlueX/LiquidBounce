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

import kotlinx.coroutines.future.await
import kotlinx.coroutines.future.future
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
import net.ccbluex.liquidproxy.api.Location
import net.ccbluex.liquidproxy.api.auth.Account
import net.ccbluex.liquidproxy.minecraft.LiquidProxy as Core

internal object LiquidProxy : EventListener {

    @Volatile
    private var signedIn: ClientAccount? = null

    val account
        get() = ClientAccountManager.clientAccount.takeIf { it != ClientAccount.EMPTY_ACCOUNT }

    val connected: String?
        get() = Core.get().settings().exit().takeIf { Core.get().routing().isRouting() }

    @Synchronized
    fun signIn(): Core {
        val account = account ?: throw LiquidProxyException("liquidbounce.liquidproxy.error.notLoggedIn")
        val core = Core.get()
        if (signedIn !== account) {
            signedIn = account
            core.enrollment().signIn(Account { ioScope.future { account.takeSession().accessToken.value } })
        }
        return core
    }

    suspend fun connect(code: String): Location {
        val core = signIn()
        val location = try {
            core.routing().connect(code).await()
        } catch (e: IllegalArgumentException) {
            throw LiquidProxyException("liquidbounce.liquidproxy.error.unknownLocation", e)
        } catch (e: IllegalStateException) {
            throw LiquidProxyException(
                if (core.enrollment().isEnrolled()) {
                    "liquidbounce.liquidproxy.error.inactive"
                } else {
                    "liquidbounce.liquidproxy.error.enrolling"
                },
                e
            )
        }
        ProxyManager.proxy = Proxy.NONE
        return location
    }

    fun disconnect() = Core.get().routing().disconnect()

    @Suppress("unused")
    private val loginHandler = handler<UserLoggedInEvent> {
        signIn()
    }

    @Suppress("unused")
    private val logoutHandler = handler<UserLoggedOutEvent> {
        disconnect()
        signedIn = null
        Core.get().enrollment().signOut()
    }

}

internal class LiquidProxyException(translationKey: String, cause: Throwable? = null) :
    Exception(translation(translationKey).string, cause)
