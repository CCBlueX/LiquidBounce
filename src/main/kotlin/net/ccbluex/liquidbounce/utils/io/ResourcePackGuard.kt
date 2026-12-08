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
package net.ccbluex.liquidbounce.utils.io

import com.google.common.net.InetAddresses
import net.ccbluex.liquidbounce.features.misc.proxy.OkHttpUrlConnection
import net.ccbluex.liquidbounce.features.misc.proxy.ProxyManager
import net.ccbluex.liquidbounce.features.module.modules.player.ModuleAntiExploit
import net.ccbluex.liquidbounce.utils.client.ServerObserver
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.resolver.ServerAddress
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.net.InetAddress
import java.net.Proxy
import java.net.URL
import java.net.URLConnection
import java.net.UnknownHostException
import java.util.Locale
import java.util.concurrent.TimeUnit

object ResourcePackGuard {

    internal const val MAX_REDIRECTS = 5

    private val blockedLocalSuffixes = listOf(
        ".localhost",
        ".local",
        ".internal",
        ".lan",
        ".home.arpa",
        ".localdomain"
    )
    private val rejectedRedirectCodes = setOf(300, 305)
    private val followedRedirectCodes = setOf(301, 302, 303, 307, 308)

    private val directBaseClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .proxy(Proxy.NO_PROXY)
            .build()
    }

    @JvmStatic
    fun openConnection(url: URL, proxy: Proxy): URLConnection? {
        val guardLocal = ModuleAntiExploit.shouldBlockLocalResourcePacks && !isConnectedToLocalServer()
        val lbProxy = ProxyManager.activeResourcePackProxy
        if (lbProxy != null) {
            return if (guardLocal) {
                OkHttpUrlConnection(url, guardedClient(lbProxy.httpClient(), proxied = true), proxied = true)
            } else {
                ProxyManager.openResourcePackConnection(url)
            }
        }
        if (!guardLocal) {
            return null
        }

        val proxied = proxy != Proxy.NO_PROXY
        val base = if (proxied) directBaseClient.newBuilder().proxy(proxy).build() else directBaseClient
        return OkHttpUrlConnection(url, guardedClient(base, proxied = proxied), proxied = proxied)
    }

    internal fun guardedClient(
        base: OkHttpClient = directBaseClient,
        proxied: Boolean,
        hostLookup: (String) -> List<InetAddress> = { InetAddress.getAllByName(it).asList() }
    ): OkHttpClient {
        val builder = base.newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
        builder.interceptors().add(0, RedirectGuardInterceptor(proxied))
        if (!proxied) {
            builder.dns(PublicOnlyDns(hostLookup))
        }
        return builder.build()
    }

    internal fun isBlockedProxiedHost(rawHost: String): Boolean {
        val cleaned = rawHost.trim().removePrefix("[").removeSuffix("]").substringBefore('%')
            .trimEnd('.').lowercase(Locale.ROOT)
        if (cleaned.isEmpty()) {
            return true
        }
        if (InetAddresses.isInetAddress(cleaned)) {
            return InetAddresses.forString(cleaned).isLocalOrPrivate()
        }
        if (cleaned == "localhost" || '.' !in cleaned || blockedLocalSuffixes.any { cleaned.endsWith(it) }) {
            return true
        }
        return cleaned.split('.').all { label ->
            label.isNotEmpty() && (label[0].isDigit() || label.startsWith("0x"))
        }
    }

    private fun isConnectedToLocalServer(): Boolean {
        val client = runCatching { Minecraft.getInstance() }.getOrNull()
        if (client?.isLocalServer == true) {
            return true
        }
        val rawAddress = client?.currentServer?.ip
            ?: ServerObserver.serverAddress?.host
            ?: ServerObserver.serverInfo?.ip
            ?: return false
        val host = if (ServerAddress.isValidAddress(rawAddress)) {
            ServerAddress.parseString(rawAddress).host
        } else {
            rawAddress
        }
        return isBlockedProxiedHost(host)
    }

    private class PublicOnlyDns(
        private val hostLookup: (String) -> List<InetAddress>
    ) : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val addresses = hostLookup(hostname)
            if (addresses.isEmpty()) {
                throw UnknownHostException("No addresses for $hostname")
            }
            for (address in addresses) {
                if (address.isLocalOrPrivate()) {
                    throw IOException("Blocked local or private resource pack address: ${address.hostAddress}")
                }
            }
            return addresses
        }
    }

    private class RedirectGuardInterceptor(
        private val proxied: Boolean
    ) : Interceptor {
        override fun intercept(chain: Interceptor.Chain): Response {
            var request = chain.request()
            for (hop in 0..MAX_REDIRECTS) {
                validateUrl(request.url)
                val response = chain.proceed(request)
                if (response.code in rejectedRedirectCodes) {
                    response.close()
                    reject("Blocked redirect status ${response.code} for ${request.url}")
                }
                if (response.code !in followedRedirectCodes) {
                    return response
                }
                val location = response.header("Location")
                response.close()
                if (location.isNullOrBlank()) {
                    reject("Redirect ${response.code} missing Location header for ${request.url}")
                }
                if (hop == MAX_REDIRECTS) {
                    reject("Blocked resource pack download exceeding $MAX_REDIRECTS redirects")
                }
                val nextUrl = request.url.resolve(location)
                    ?: reject("Invalid redirect Location '$location'")
                request = buildNextRequest(request, nextUrl)
            }
            reject("Blocked resource pack download exceeding $MAX_REDIRECTS redirects")
        }

        private fun buildNextRequest(previous: Request, nextUrl: HttpUrl): Request {
            val builder = previous.newBuilder().url(nextUrl).removeHeader("Host")
            if (!previous.url.host.equals(nextUrl.host, ignoreCase = true) || previous.url.port != nextUrl.port) {
                builder.removeHeader("Authorization").removeHeader("Cookie")
            }
            return builder.build()
        }

        private fun validateUrl(url: HttpUrl) {
            if (url.scheme != "http" && url.scheme != "https") {
                reject("Blocked unsupported resource pack scheme '${url.scheme}'")
            }
            if (proxied && isBlockedProxiedHost(url.host)) {
                reject("Blocked local or internal resource pack host '${url.host}'")
            }
        }

        private fun reject(message: String): Nothing = throw IOException(message)
    }

}

internal fun InetAddress.isLocalOrPrivate(): Boolean {
    if (isLoopbackAddress || isAnyLocalAddress || isLinkLocalAddress || isSiteLocalAddress || isMulticastAddress) {
        return true
    }
    val bytes = address
    return when (bytes.size) {
        4 -> isPrivateIpv4Prefix(bytes[0].toInt() and 0xFF, bytes[1].toInt() and 0xFF)
        16 -> isPrivateIpv6Address(bytes)
        else -> true
    }
}

private fun isPrivateIpv4Prefix(b0: Int, b1: Int): Boolean = when (b0) {
    0, 10, 127 -> true
    100 -> (b1 and 0xC0) == 64
    169 -> b1 == 254
    172 -> b1 in 16..31
    192 -> b1 == 168
    198 -> b1 == 18 || b1 == 19
    else -> b0 >= 224
}

private fun isPrivateIpv6Address(bytes: ByteArray): Boolean {
    val b0 = bytes[0].toInt() and 0xFF
    val b1 = bytes[1].toInt() and 0xFF
    val b2 = bytes[2].toInt() and 0xFF
    val b3 = bytes[3].toInt() and 0xFF
    if ((b0 and 0xFE) == 0xFC || (b0 == 0xFE && (b1 and 0xC0) == 0x80)) {
        return true
    }

    val isNat64Head = b0 == 0x00 && b1 == 0x64 && b2 == 0xFF && b3 == 0x9B
    if (isNat64Head && bytes[4].toInt() == 0 && (bytes[5].toInt() and 0xFF) == 0x01) {
        return true
    }
    if (b0 == 0x20 && b1 == 0x02 && isPrivateIpv4Prefix(b2, b3)) {
        return true
    }

    val isMapped = (0..9).all { bytes[it].toInt() == 0 } && (10..11).all { (bytes[it].toInt() and 0xFF) == 0xFF }
    val isCompatible = (0..11).all { bytes[it].toInt() == 0 } && (12..15).any { bytes[it].toInt() != 0 }
    val isTranslated = (0..7).all { bytes[it].toInt() == 0 } &&
        (8..9).all { (bytes[it].toInt() and 0xFF) == 0xFF } &&
        (10..11).all { bytes[it].toInt() == 0 }
    val isNat64WellKnown = isNat64Head && (4..11).all { bytes[it].toInt() == 0 }
    val embedsTailIpv4 = isMapped || isCompatible || isTranslated || isNat64WellKnown
    return embedsTailIpv4 && isPrivateIpv4Prefix(bytes[12].toInt() and 0xFF, bytes[13].toInt() and 0xFF)
}
