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

import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.security.MessageDigest
import kotlin.io.path.inputStream
import kotlin.io.path.readText
import kotlin.io.path.writeBytes
import kotlin.io.path.writeText
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertFailsWith

class PathExtTest {

    @TempDir
    lateinit var folder: Path

    @Test
    fun `replaces an existing config without a separate delete`() {
        val target = folder.resolve("settings.json")
        val source = folder.resolve("settings.json.tmp")
        target.writeText("old settings")
        source.writeText("new settings")

        assertEquals(target, source.atomicMoveTo(target))

        assertEquals("new settings", target.readText())
        assertFalse(Files.exists(source))
    }

    @Test
    fun `missing temporary file does not remove the saved config`() {
        val target = folder.resolve("settings.json")
        target.writeText("saved settings")

        assertFailsWith<NoSuchFileException> {
            folder.resolve("settings.json.tmp").atomicMoveTo(target)
        }

        assertEquals("saved settings", target.readText())
    }

    @Test
    fun `first save moves to a new target`() {
        val target = folder.resolve("settings.json")
        val source = folder.resolve("settings.json.tmp")
        source.writeText("first settings")

        source.atomicMoveTo(target)

        assertEquals("first settings", target.readText())
        assertFalse(Files.exists(source))
    }

    @Test
    fun `atomic write replaces the file without leaving the temporary one`() {
        val target = folder.resolve("settings.json")
        target.writeText("old settings")

        target.atomicWrite { it.writeText("new settings") }

        assertEquals("new settings", target.readText())
        assertEquals(1L, Files.list(folder).use { it.count() })
    }

    @Test
    fun `failed atomic write keeps the previous content`() {
        val target = folder.resolve("settings.json")
        target.writeText("old settings")

        assertFailsWith<IllegalStateException> {
            target.atomicWrite {
                it.writeText("partial settings")
                error("writing failed")
            }
        }

        assertEquals("old settings", target.readText())
        assertEquals(1L, Files.list(folder).use { it.count() })
    }

    @Test
    fun `digest matches a streaming hash of the whole file (small)`() {
        val file = folder.resolve("payload.bin")
        file.writeBytes(Random(1337).nextBytes(5525))

        for (algorithm in arrayOf("MD5", "SHA-256", "SHA-512")) {
            assertContentEquals(file.streamDigest(algorithm), file.digest(algorithm), algorithm)
        }
    }

    @Test
    fun `digest matches a streaming hash of the whole file`() {
        val file = folder.resolve("payload.bin")
        file.writeBytes(Random(42).nextBytes(32 * 1024 + 123))

        for (algorithm in arrayOf("MD5", "SHA-256", "SHA-512")) {
            assertContentEquals(file.streamDigest(algorithm), file.digest(algorithm), algorithm)
        }
    }

    @Test
    fun `digest matches a streaming hash for a mapped file`() {
        val file = folder.resolve("payload.bin")
        file.writeBytes(Random(7).nextBytes(128 * 1024 + 123))

        assertContentEquals(
            file.streamDigest("SHA-256"),
            file.digest("SHA-256"),
        )
    }

    @Test
    fun `digest matches a streaming hash when a mapped file spans several chunks`() {
        val file = folder.resolve("payload.bin")
        file.writeBytes(Random(7).nextBytes(128 * 1024 + 123))

        assertContentEquals(
            file.streamDigest("SHA-256"),
            file.digest("SHA-256", chunkSize = 4096),
        )
    }

    /**
     * traditional code
     */
    private fun Path.streamDigest(algorithm: String): ByteArray {
        val digest = MessageDigest.getInstance(algorithm)
        inputStream().use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) {
                    break
                }
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest()
    }

}
