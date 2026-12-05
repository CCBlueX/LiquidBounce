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
import net.ccbluex.liquidproxy.minecraft.LiquidProxy as Mod

internal object LiquidProxy : EventListener {

    val account
        get() = ClientAccountManager.clientAccount.takeIf { it != ClientAccount.EMPTY_ACCOUNT }

    val connected: String?
        get() = Mod.settings.exit.takeIf { Mod.routing.isRouting }

    @Synchronized
    fun signIn(): Mod {
        val account = account ?: throw LiquidProxyException("liquidbounce.liquidproxy.error.notLoggedIn")
        if ((Mod.enrollment.account.value as? LinkedAccount)?.client !== account) {
            Mod.enrollment.signIn(LinkedAccount(account))
        }
        return Mod
    }

    suspend fun connect(code: String): Location {
        val location = signIn().routing.connect(code)
        ProxyManager.proxy = Proxy.NONE
        return location
    }

    fun disconnect() = Mod.routing.disconnect()

    @Suppress("unused")
    private val loginHandler = handler<UserLoggedInEvent> {
        signIn()
    }

    @Suppress("unused")
    private val logoutHandler = handler<UserLoggedOutEvent> {
        disconnect()
        Mod.enrollment.signOut()
    }

    private class LinkedAccount(val client: ClientAccount) : Account {
        override suspend fun accessToken() = client.takeSession().accessToken.value
    }

}

internal class LiquidProxyException(translationKey: String) : Exception(translation(translationKey).string)
