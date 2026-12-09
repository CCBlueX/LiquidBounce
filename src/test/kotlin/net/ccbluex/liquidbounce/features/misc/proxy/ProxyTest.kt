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
import net.ccbluex.proxymanager.ProxyServer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ProxyTest {

    @Test
    fun `port 0 and ports above 65535 are rejected`() {
        assertFalse(0 in Proxy.PORTS)
        assertFalse(65536 in Proxy.PORTS)
        assertTrue(1 in Proxy.PORTS)
        assertTrue(65535 in Proxy.PORTS)
    }

    @Test
    fun `the selected proxy is found after its check and favorite changed the list entry`() {
        val selected = Proxy("1.2.3.4", 1080, Proxy.credentials(SOCKS5, "user", "pass"), SOCKS5)
        val checked = selected.copy(
            credentials = Proxy.credentials(SOCKS5, "user", "pass"),
            ipInfo = IpInfoApi.IpData("1.2.3.4", null, null, null, "DE", null, null, null, null),
            favorite = true,
        )
        val proxies = listOf(Proxy("5.6.7.8", 1080, null, SOCKS5), checked)

        assertEquals(-1, proxies.indexOf(selected))
        assertEquals(1, proxies.indexOfSame(selected))
    }

    @Test
    fun `an empty password on edit keeps the stored one`() {
        val stored = Proxy.credentials(SOCKS5, "user", "secret")

        assertEquals("secret", Proxy.credentials(SOCKS5, "user", "", stored)?.password)
        assertEquals("new", Proxy.credentials(SOCKS5, "user", "new", stored)?.password)
        assertNull(Proxy.credentials(SOCKS5, "", "", stored))
    }

    @Test
    fun `a Hysteria2 proxy signs in with the password alone`() {
        val credentials = Proxy.credentials(ProxyServer.Type.HYSTERIA2, "", "letmein")
        val server = Proxy("hy.example.net", 443, credentials, ProxyServer.Type.HYSTERIA2).server()

        assertNull(server.username)
        assertEquals("letmein", server.password)
    }

    private companion object {
        val SOCKS5 = ProxyServer.Type.SOCKS5
    }

}
