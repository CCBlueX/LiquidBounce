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

import com.google.gson.JsonObject
import net.ccbluex.liquidbounce.api.core.HttpException
import net.ccbluex.liquidbounce.api.core.HttpMethod
import java.nio.charset.StandardCharsets
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AccountValidityTest {

    private fun jwtWithExp(expSeconds: Long): String {
        val encoder = Base64.getUrlEncoder().withoutPadding()
        val header = encoder.encodeToString("""{"alg":"RS256"}""".toByteArray(StandardCharsets.UTF_8))
        val payload = encoder.encodeToString("""{"exp":$expSeconds}""".toByteArray(StandardCharsets.UTF_8))
        return "$header.$payload.sig"
    }

    @Test
    fun `expired session jwt marks SessionAccount invalid and rejects login`() {
        val expiredToken = jwtWithExp(1_000_000L)
        val json = JsonObject().apply {
            addProperty("type", AccountService.SESSION.serialName)
            addProperty("name", "OldSessionAlt")
            addProperty("uuid", "4a8f12c0-7d31-4e92-b1a0-91e4f28c3b11")
            addProperty("accessToken", expiredToken)
        }
        val account = MinecraftAccount.fromJson(json)

        assertTrue(isJwtExpired(expiredToken, nowMillis = 2_000_000_000L))
        assertTrue(account.isInvalid)
        assertFailsWith<IllegalStateException> {
            account.login()
        }
    }

    @Test
    fun `future session jwt is valid`() {
        val futureExp = System.currentTimeMillis() / 1000L + 3600L
        val token = jwtWithExp(futureExp)
        val account = SessionAccount(token)

        assertFalse(isJwtExpired(token))
        assertFalse(account.isInvalid)
    }

    @Test
    fun `opaque non-jwt session token is not treated as expired`() {
        val account = SessionAccount("not-a-jwt-token")

        assertFalse(isJwtExpired("not-a-jwt-token"))
        assertFalse(account.isInvalid)
    }

    @Test
    fun `invalid flag round-trips through json serialization`() {
        val account = CrackedAccount("Steve")
        account.markInvalid(true)

        val restored = MinecraftAccount.fromJson(account.toJson())
        assertTrue(restored.isInvalid)

        restored.markInvalid(false)
        assertFalse(MinecraftAccount.fromJson(restored.toJson()).isInvalid)
    }

    @Test
    fun `max long exp jwt does not overflow to expired`() {
        val token = jwtWithExp(Long.MAX_VALUE)
        assertFalse(isJwtExpired(token))
    }

    @Test
    fun `rate limit and timeout errors do not invalidate accounts`() {
        fun httpError(code: Int) = HttpException(HttpMethod.POST, "https://example.com", code, "")

        assertTrue(isAccountInvalidationError(httpError(401)))
        assertTrue(isAccountInvalidationError(httpError(403)))
        assertFalse(isAccountInvalidationError(httpError(408)))
        assertFalse(isAccountInvalidationError(httpError(429)))
        assertFalse(isAccountInvalidationError(httpError(500)))
    }

}
