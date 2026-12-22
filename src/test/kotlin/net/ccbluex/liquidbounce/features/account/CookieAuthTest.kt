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

import okhttp3.HttpUrl.Companion.toHttpUrl
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class CookieAuthTest {

    @Test
    fun `parse netscape cookies skips disabled and comments and handles HttpOnly prefix`() {
        val text = """
            # Netscape HTTP Cookie File
            .live.com	TRUE	/	TRUE	3784011825	MSPAuth	Disabled
            .live.com	TRUE	/	TRUE	3784011825	WLSSC	secret_value
            #HttpOnly_.login.live.com	FALSE	/	TRUE	3784011825	MSPRequ	req_val
        """.trimIndent()

        val cookies = parseCookieText(text)
        assertEquals(2, cookies.size)
        assertEquals("WLSSC", cookies[0].name)
        assertEquals("secret_value", cookies[0].value)
        assertEquals(".live.com", cookies[0].domain)
        assertTrue(cookies[0].secure)
        assertFalse(cookies[0].hostOnly)
        assertEquals("MSPRequ", cookies[1].name)
        assertEquals(".login.live.com", cookies[1].domain)
        assertTrue(cookies[1].hostOnly)
    }

    @Test
    fun `parse json cookies array`() {
        val text = """
            [
                {"domain": ".live.com", "path": "/", "secure": true, "hostOnly": true, "expirationDate": 3784011825.5, "name": "WLSSC", "value": "abc"},
                {"domain": ".live.com", "path": "/", "secure": false, "name": "MSPAuth", "value": "Disabled"}
            ]
        """.trimIndent()

        val cookies = parseCookieText(text)
        assertEquals(1, cookies.size)
        assertEquals("WLSSC", cookies[0].name)
        assertEquals(3784011825L, cookies[0].expires)
        assertTrue(cookies[0].hostOnly)
    }

    @Test
    fun `parse zip archive extracts multiple cookie txt entries`() {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zos ->
            zos.putNextEntry(ZipEntry("AccountOne.txt"))
            zos.write(".live.com\tTRUE\t/\tTRUE\t3784011825\tWLSSC\tone\n".toByteArray(StandardCharsets.UTF_8))
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("nested/AccountTwo.txt"))
            zos.write(".live.com\tTRUE\t/\tTRUE\t3784011825\tWLSSC\ttwo\n".toByteArray(StandardCharsets.UTF_8))
            zos.closeEntry()
        }

        val entries = parseCookieFile("accounts", out.toByteArray())
        assertEquals(2, entries.size)
        assertEquals("AccountOne.txt", entries[0].first)
        assertEquals("one", entries[0].second.single().value)
        assertEquals("AccountTwo.txt", entries[1].first)
        assertEquals("two", entries[1].second.single().value)
    }

    @Test
    fun `extract XBL identity token from SISU payload`() {
        val json = """
            [
                {"Item1":"http://auth.xboxlive.com","Item2":{"Token":"xbl","DisplayClaims":{"xui":[{"uhs":"u1"}]}}},
                {"Item1":"rp://api.minecraftservices.com/","Item2":{"Token":"mc_xsts","DisplayClaims":{"xui":[{"uhs":"12345"}]}}}
            ]
        """.trimIndent()
        val encoded = Base64.getUrlEncoder().withoutPadding().encodeToString(json.toByteArray(StandardCharsets.UTF_8))

        val identity = extractXblIdentityToken(encoded)
        assertEquals("XBL3.0 x=12345;mc_xsts", identity)
    }

    @Test
    fun `extract auto submit continue form`() {
        val html = """
            <html><head><title>Continue</title></head><body>
            <form method="POST" action="https://sisu.xboxlive.com/connect/oauth/XboxLive?a=1&amp;b=2">
                <input type="hidden" name="code" value="M.C500_abc" />
                <input type="hidden" name="state" value="xyz" />
            </form></body></html>
        """.trimIndent()

        val req = extractAutoSubmitForm(html, "https://login.live.com/oauth20_authorize.srf".toHttpUrl())
        assertNotNull(req)
        assertEquals("POST", req.method)
        assertEquals("https://sisu.xboxlive.com/connect/oauth/XboxLive?a=1&b=2", req.url.toString())
    }

}
