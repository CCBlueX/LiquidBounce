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

import net.ccbluex.liquidbounce.api.core.HttpException
import net.ccbluex.liquidbounce.api.core.HttpMethod
import net.lenni0451.commons.httpclient.HttpResponse
import net.lenni0451.commons.httpclient.exceptions.HttpRequestException
import net.raphimc.minecraftauth.msa.exception.MsaRequestException
import java.io.IOException
import java.net.URI
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AccountValidityTest {

    private fun token(payload: String): String {
        val encoded = Base64.getUrlEncoder().withoutPadding().encodeToString(payload.encodeToByteArray())
        return "e30.$encoded.sig"
    }

    private fun response(code: Int) = HttpResponse(URI("https://example.com").toURL(), code, byteArrayOf(), emptyMap())

    @Test
    fun `expired session jwt marks SessionAccount invalid and rejects login`() {
        val json = SessionAccount(token("""{"exp":1}""")).toJson()
        json.addProperty("name", "Steve")
        for (hasProfile in listOf(false, true)) {
            if (hasProfile) json.addProperty("uuid", "4a8f12c0-7d31-4e92-b1a0-91e4f28c3b11")
            val account = MinecraftAccount.fromJson(json)
            assertTrue(account.isInvalid)
            assertFailsWith<IllegalStateException> { account.login() }
            assertFalse(account.toJson().has("invalid"))
        }
    }

    @Test
    fun `expiry uses seconds including the exact fractional boundary`() {
        val account = SessionAccount(token("""{"exp":2.5}"""))
        assertFalse(account.hasExpired(2499))
        assertTrue(account.hasExpired(2500))
        assertFalse(SessionAccount(token("""{"exp":${Long.MAX_VALUE}}""")).hasExpired(Long.MAX_VALUE))
    }

    @Test
    fun `opaque and malformed tokens have no known expiry`() {
        for (value in listOf("opaque", "bad.%.token", token("["), token("{}"), token("""{"exp":"1"}"""))) {
            assertFalse(SessionAccount(value).isInvalid)
        }
    }

    @Test
    fun `session rejection survives a restart and an unrelated login error`() {
        val account = SessionAccount("opaque")
        val legacy = account.toJson()
        assertFalse(MinecraftAccount.fromJson(legacy).isInvalid)
        account.recordLoginFailure(HttpRequestException(response(401)))
        val restored = MinecraftAccount.fromJson(account.toJson())
        restored.recordLoginFailure(IOException("offline"))
        assertTrue(restored.isInvalid)
        assertTrue(restored.toJson().get("invalid").asBoolean)
    }

    @Test
    fun `only an invalid Microsoft grant marks the account for sign-in`() {
        val account = MicrosoftAccount()
        account.recordLoginFailure(HttpRequestException(response(401)))
        account.recordLoginFailure(MsaRequestException(response(400), "invalid_client", ""))
        account.recordLoginFailure(MsaRequestException(response(503), "invalid_grant", ""))
        assertFalse(account.isInvalid)
        account.recordLoginFailure(MsaRequestException(response(400), "invalid_grant", ""))
        assertTrue(account.isInvalid)
    }

    @Test
    fun `permission failures and temporary errors leave accounts usable`() {
        val session = SessionAccount("opaque")
        val altening = AlteningAccount()
        for (code in listOf(400, 403, 404, 408, 429, 500)) {
            session.recordLoginFailure(HttpRequestException(response(code)))
            altening.recordLoginFailure(HttpException(HttpMethod.POST, "https://example.com", code, ""))
        }
        session.recordLoginFailure(IllegalStateException("profile not available"))
        session.recordLoginFailure(IOException("offline"))
        assertFalse(session.isInvalid)
        assertFalse(altening.isInvalid)
        altening.recordLoginFailure(HttpException(HttpMethod.POST, "https://example.com", 401, ""))
        assertTrue(altening.isInvalid)
        val cracked = CrackedAccount("Steve").toJson().apply { addProperty("invalid", true) }
        assertFalse(MinecraftAccount.fromJson(cracked).isInvalid)
    }

}
