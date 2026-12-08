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
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.io.IOException
import java.net.Inet6Address
import java.net.InetAddress
import java.net.URI
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ResourcePackGuardTest {

    @Test
    fun `private local and embedded ipv6 addresses are blocked while public addresses pass`() {
        val blockedLiterals = listOf(
            "127.0.0.1",
            "0.0.0.0",
            "10.0.0.1",
            "100.64.0.1",
            "169.254.169.254",
            "172.16.0.1",
            "192.168.1.1",
            "198.18.0.1",
            "224.0.0.1",
            "::1",
            "fc00::1",
            "fe80::1",
            "64:ff9b::127.0.0.1",
            "64:ff9b:1::1",
            "2002:7f00:0001::1",
            "2002:c0a8:0101::1"
        )
        for (literal in blockedLiterals) {
            assertTrue(InetAddresses.forString(literal).isLocalOrPrivate(), literal)
        }

        val ipv4MappedLoopback = Inet6Address.getByAddress(
            "mapped-loopback",
            byteArrayOf(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, -1, -1, 127, 0, 0, 1),
            null
        )
        assertTrue(ipv4MappedLoopback.isLocalOrPrivate())

        val ipv4TranslatedPrivate = Inet6Address.getByAddress(
            "translated-private",
            byteArrayOf(0, 0, 0, 0, 0, 0, 0, 0, -1, -1, 0, 0, 10, 0, 0, 1),
            null
        )
        assertTrue(ipv4TranslatedPrivate.isLocalOrPrivate())

        val allowedLiterals = listOf("93.184.216.34", "1.1.1.1", "2606:2800:220:1::1")
        for (literal in allowedLiterals) {
            assertFalse(InetAddresses.forString(literal).isLocalOrPrivate(), literal)
        }
    }

    @Test
    fun `proxied host filter rejects local literals suffixes and single-label hosts without dns`() {
        val blockedHosts = listOf(
            "localhost",
            "127.0.0.1",
            "192.168.1.1",
            "198.18.0.1",
            "0177.0.0.1",
            "printer.local",
            "metadata.internal",
            "router"
        )
        for (host in blockedHosts) {
            assertTrue(ResourcePackGuard.isBlockedProxiedHost(host), host)
        }
        assertFalse(ResourcePackGuard.isBlockedProxiedHost("packs.example.com"))
        assertFalse(ResourcePackGuard.isBlockedProxiedHost("93.184.216.34"))
    }

    @Test
    fun `redirects to loopback or rejected redirect codes fail before connecting to target`() {
        val requestedUrls = mutableListOf<String>()
        val client = ResourcePackGuard.guardedClient(
            base = OkHttpClient.Builder()
                .addInterceptor { chain ->
                    val url = chain.request().url.toString()
                    requestedUrls.add(url)
                    when {
                        url.endsWith("/redirect-loopback") -> Response.Builder()
                            .request(chain.request())
                            .protocol(Protocol.HTTP_1_1)
                            .code(302)
                            .message("Found")
                            .header("Location", "http://127.0.0.1:8080/internal")
                            .body(ByteArray(0).toResponseBody())
                            .build()
                        url.endsWith("/multiple-choices") -> Response.Builder()
                            .request(chain.request())
                            .protocol(Protocol.HTTP_1_1)
                            .code(300)
                            .message("Multiple Choices")
                            .header("Location", "https://cdn.example.com/pack.zip")
                            .body(ByteArray(0).toResponseBody())
                            .build()
                        else -> Response.Builder()
                            .request(chain.request())
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .body("ok".toResponseBody())
                            .build()
                    }
                }
                .build(),
            proxied = true
        )

        val loopbackConn = OkHttpUrlConnection(
            URI("https://packs.example.com/redirect-loopback").toURL(),
            client,
            proxied = true
        )
        assertFailsWith<IOException> { loopbackConn.responseCode }
        assertEquals(listOf("https://packs.example.com/redirect-loopback"), requestedUrls)

        val status300Conn = OkHttpUrlConnection(
            URI("https://packs.example.com/multiple-choices").toURL(),
            client,
            proxied = true
        )
        assertFailsWith<IOException> { status300Conn.responseCode }
    }

    @Test
    fun `direct dns guard blocks local addresses before socket connect`() {
        val client = ResourcePackGuard.guardedClient(
            proxied = false,
            hostLookup = { listOf(InetAddress.getByName("127.0.0.1")) }
        )
        val conn = OkHttpUrlConnection(
            URI("http://rebind.example.com/pack.zip").toURL(),
            client,
            proxied = false
        )
        assertFailsWith<IOException> { conn.responseCode }
    }

}
