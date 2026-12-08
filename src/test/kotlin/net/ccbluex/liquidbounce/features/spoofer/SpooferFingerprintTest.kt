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
package net.ccbluex.liquidbounce.features.spoofer

import net.ccbluex.liquidbounce.test.MinecraftBootstrap
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeAll
import java.nio.file.Path
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class SpooferFingerprintTest {

    companion object {
        @JvmStatic
        @BeforeAll
        fun bootstrap() {
            MinecraftBootstrap.ensureInitialized()
        }
    }

    @AfterEach
    fun tearDown() {
        SpooferFingerprint.enabled = true
    }

    @Test
    fun `cache paths partition by both account and normalized server address`() {
        SpooferFingerprint.enabled = true
        val cacheDir = Path.of("/tmp/lb-cache")
        val packId = UUID.fromString("11111111-1111-1111-1111-111111111111")
        val accountA = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa")
        val accountB = UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb")
        val original = cacheDir.resolve(packId.toString())

        val serverOne = SpooferFingerprint.packCachePath(
            cacheDir = cacheDir,
            original = original,
            accountId = accountA,
            packId = packId,
            serverAddress = "Play.Example.NET."
        )
        val serverOneExplicitPort = SpooferFingerprint.packCachePath(
            cacheDir = cacheDir,
            original = original,
            accountId = accountA,
            packId = packId,
            serverAddress = "play.example.net:25565"
        )
        val serverOneFromAccountPath = SpooferFingerprint.packCachePath(
            cacheDir = cacheDir,
            original = cacheDir.resolve(accountA.toString()).resolve(packId.toString()),
            accountId = accountA,
            packId = packId,
            serverAddress = "play.example.net"
        )
        val serverTwo = SpooferFingerprint.packCachePath(
            cacheDir = cacheDir,
            original = original,
            accountId = accountA,
            packId = packId,
            serverAddress = "play.other.org:25565"
        )
        val accountBServerOne = SpooferFingerprint.packCachePath(
            cacheDir = cacheDir,
            original = original,
            accountId = accountB,
            packId = packId,
            serverAddress = "play.example.net:25565"
        )

        assertEquals(serverOne, serverOneExplicitPort)
        assertEquals(serverOne, serverOneFromAccountPath)
        assertNotEquals(serverOne, serverTwo)
        assertNotEquals(serverOne, accountBServerOne)
        assertEquals(packId.toString(), serverOne.fileName.toString())
        assertEquals(16, serverOne.parent.fileName.toString().length)
        assertEquals(accountA.toString(), serverOne.parent.parent.fileName.toString())
    }

    @Test
    fun `disabled spoofer or unrelated custom paths return the original path`() {
        val cacheDir = Path.of("/tmp/lb-cache")
        val packId = UUID.fromString("11111111-1111-1111-1111-111111111111")
        val accountId = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa")
        val original = cacheDir.resolve(packId.toString())
        val customPath = cacheDir.resolve("custom-mod").resolve(packId.toString())

        SpooferFingerprint.enabled = true
        assertEquals(
            customPath,
            SpooferFingerprint.packCachePath(
                cacheDir = cacheDir,
                original = customPath,
                accountId = accountId,
                packId = packId,
                serverAddress = "play.example.net"
            )
        )

        SpooferFingerprint.enabled = false
        assertEquals(
            original,
            SpooferFingerprint.packCachePath(
                cacheDir = cacheDir,
                original = original,
                accountId = accountId,
                packId = packId,
                serverAddress = "play.example.net"
            )
        )
    }

}
