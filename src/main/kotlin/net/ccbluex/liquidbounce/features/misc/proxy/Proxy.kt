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

import com.google.gson.JsonObject
import com.google.gson.annotations.SerializedName
import net.ccbluex.liquidbounce.api.thirdparty.IpInfoApi
import net.ccbluex.liquidbounce.config.gson.interopGson
import net.ccbluex.proxymanager.Proxy.Companion.parse as parseLink
import net.ccbluex.proxymanager.ProxyServer
import net.ccbluex.proxymanager.Tls
import net.ccbluex.proxymanager.minecraft.network.Use
import net.ccbluex.proxymanager.minecraft.network.onlyFor

/**
 * Contains serializable proxy data
 */
data class Proxy(
    val host: String,
    val port: Int,
    val credentials: Credentials?,
    val type: ProxyServer.Type?,
    @SerializedName("proxyLogin", alternate = ["forwardAuthentication"])
    var proxyLogin: Boolean = false,
    var proxyResourcePacks: Boolean = true,
    var proxyDns: Boolean = true,
    var ipInfo: IpInfoApi.IpData? = null,
    var favorite: Boolean = false
) {

    /**
     * True when [other] connects to the same proxy as the same user; passwords and settings may differ.
     */
    fun isSameAs(other: Proxy) = host.equals(other.host, ignoreCase = true) && port == other.port &&
        (type ?: ProxyServer.Type.SOCKS5) == (other.type ?: ProxyServer.Type.SOCKS5) &&
        credentials?.username == other.credentials?.username

    fun server(): ProxyServer {
        val type = type ?: ProxyServer.Type.SOCKS5
        val isHysteria2 = type == ProxyServer.Type.HYSTERIA2
        val auth = credentials?.run { if (username.isEmpty()) password else "$username:$password" }
        return ProxyServer(
            type,
            host,
            port,
            username = credentials?.username.takeUnless { isHysteria2 },
            password = if (isHysteria2) auth else credentials?.password,
        )
    }

    fun route() = server().onlyFor(
        setOfNotNull(
            Use.PLAY,
            Use.PING,
            Use.DNS.takeIf { proxyDns },
            Use.LOGIN.takeIf { proxyLogin },
            Use.RESOURCE_PACKS.takeIf { proxyResourcePacks },
        ),
    )

    class Credentials(val username: String, val password: String)

    companion object {

        val PORTS = 1..65535

        @JvmField
        val NONE = Proxy("", 0, null, ProxyServer.Type.SOCKS5)

        fun parse(text: String): Proxy {
            val server = parseLink(text) as ProxyServer
            require(server.tls == Tls()) { "Hysteria2 links with sni, insecure or pinSHA256 are not supported" }
            return Proxy(
                server.host,
                server.port,
                credentials(server.type, server.username.orEmpty(), server.password.orEmpty()),
                server.type,
            )
        }

        @JvmStatic
        @JvmOverloads
        fun credentials(
            type: ProxyServer.Type,
            username: String,
            password: String,
            stored: Credentials? = null,
        ): Credentials? {
            val password = password.ifEmpty { stored?.password.orEmpty() }
            return if (password.isBlank() || username.isBlank() && type != ProxyServer.Type.HYSTERIA2) {
                null
            } else {
                Credentials(username, password)
            }
        }
    }

}

fun List<Proxy>.indexOfSame(proxy: Proxy) = indexOfFirst { entry -> entry.isSameAs(proxy) }

fun Proxy.toJson(id: Int) = interopGson.toJsonTree(this).asJsonObject.apply {
    addProperty("id", id)
    addProperty("type", (type ?: ProxyServer.Type.SOCKS5).name)
    (get("credentials") as? JsonObject)?.remove("password")
    addProperty("hasPassword", credentials != null)
}
