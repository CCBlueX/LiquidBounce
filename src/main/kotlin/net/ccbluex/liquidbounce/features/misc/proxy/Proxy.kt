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
package net.ccbluex.liquidbounce.features.misc.proxy

import net.ccbluex.liquidbounce.api.thirdparty.IpInfoApi
import net.ccbluex.liquidproxy.transport.ProxyServer
import net.ccbluex.liquidproxy.transport.Purpose

/**
 * Contains serializable proxy data
 */
data class Proxy(
    val host: String,
    val port: Int,
    val credentials: Credentials?,
    val type: Type?,
    var forwardAuthentication: Boolean = false,
    var proxyResourcePacks: Boolean = false,
    var proxyDns: Boolean = false,
    var ipInfo: IpInfoApi.IpData? = null,
    var favorite: Boolean = false
) {

    enum class Type {
        HTTP,
        SOCKS5,
    }

    /**
     * True when [other] connects to the same proxy as the same user; passwords and settings may differ.
     */
    fun isSameAs(other: Proxy) = host.equals(other.host, ignoreCase = true) && port == other.port &&
        (type ?: Type.SOCKS5) == (other.type ?: Type.SOCKS5) && credentials?.username == other.credentials?.username

    fun server() = ProxyServer(
        if (type == Type.HTTP) ProxyServer.Type.HTTP else ProxyServer.Type.SOCKS5,
        host,
        port,
        credentials?.username,
        credentials?.password,
        setOfNotNull(
            Purpose.PLAY,
            Purpose.PING,
            Purpose.LOOKUP.takeIf { proxyDns },
            Purpose.AUTHENTICATION.takeIf { forwardAuthentication },
            Purpose.DOWNLOAD.takeIf { proxyResourcePacks },
        ),
    )

    class Credentials(val username: String, val password: String)

    companion object {

        @JvmField
        val NONE = Proxy("", 0, null, Type.SOCKS5)

        fun parse(text: String) = ProxyServer.parse(text).let { server ->
            Proxy(
                server.host,
                server.port,
                credentials(server.username.orEmpty(), server.password.orEmpty()),
                if (server.type == ProxyServer.Type.HTTP) Type.HTTP else Type.SOCKS5,
            )
        }

        @JvmStatic
        fun credentials(username: String, password: String): Credentials? {
            return if (username.isBlank() || password.isBlank()) {
                null
            } else {
                Credentials(username, password)
            }
        }
    }

}
