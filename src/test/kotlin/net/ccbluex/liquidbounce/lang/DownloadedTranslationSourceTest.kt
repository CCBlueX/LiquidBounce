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
package net.ccbluex.liquidbounce.lang

import kotlinx.coroutines.runBlocking
import net.ccbluex.liquidbounce.test.MinecraftBootstrap
import org.apache.commons.codec.digest.DigestUtils.sha256Hex
import org.junit.jupiter.api.io.TempDir
import java.io.IOException
import java.nio.file.Path
import kotlin.io.path.exists
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DownloadedTranslationSourceTest {

    companion object {
        init {
            MinecraftBootstrap.ensureInitialized()
        }
    }

    @TempDir
    lateinit var root: Path

    private val host = HashMap<String, ByteArray>()

    private val requests = ArrayList<String>()

    private fun session(version: String = "1.0.0") =
        DownloadedTranslationSource({ root }, { version }) { channel, file ->
            requests += "$channel/$file"
            host["$channel/$file"]
        }

    private suspend fun DownloadedTranslationSource.sync(code: String) = refresh() or download(code)

    private fun publish(channel: String, vararg translations: Pair<String, String>) {
        val languages = translations.joinToString(",") { (code, json) ->
            host["$channel/$code.json"] = json.toByteArray()
            """{"code":"$code","minecraft":"$code","file":"$code.json","sha256":"${sha256Hex(json)}"}"""
        }
        host["$channel/index.json"] = """{"languages":[$languages]}""".toByteArray()
    }

    @Test
    fun `a version without published translations reads next`() = runBlocking {
        publish("next", "de_de" to """{"liquidbounce.test":"Hallo"}""")
        val source = session()

        assertTrue(source.sync("de_de"))

        assertEquals(mapOf("liquidbounce.test" to "Hallo"), source.load("de_de"))
        assertEquals(listOf("de_de"), source.codes)
        assertTrue(source.has("DE_DE"))
        assertNull(source.load("fr_fr"))
    }

    @Test
    fun `a version with published translations ignores next`() = runBlocking {
        publish("next", "de_de" to """{"liquidbounce.test":"Servus"}""")
        publish("1.0.0", "de_de" to """{"liquidbounce.test":"Hallo"}""")
        val source = session()

        source.sync("de_de")

        assertEquals(mapOf("liquidbounce.test" to "Hallo"), source.load("de_de"))
    }

    @Test
    fun `an unofficial build never asks for its version`() = runBlocking {
        publish("next", "de_de" to "{}")

        session("unofficial").sync("de_de")

        assertEquals(listOf("next/index.json", "next/de_de.json"), requests)
    }

    @Test
    fun `a downloaded translation is not requested again`() = runBlocking {
        publish("next", "de_de" to """{"liquidbounce.test":"Hallo"}""")
        val source = session()
        source.sync("de_de")
        requests.clear()

        assertFalse(source.sync("de_de"))

        assertEquals(emptyList(), requests)
    }

    @Test
    fun `the next session reads the cache without connection`() = runBlocking {
        publish("next", "de_de" to """{"liquidbounce.test":"Hallo"}""")
        session().sync("de_de")
        var attempts = 0
        val offline = DownloadedTranslationSource({ root }, { "1.0.0" }) { _, _ ->
            attempts++
            throw IOException("offline")
        }

        assertEquals(mapOf("liquidbounce.test" to "Hallo"), offline.load("de_de"))
        assertFalse(offline.sync("de_de"))
        assertEquals(1, attempts)
    }

    @Test
    fun `a changed translation is downloaded in the next session`() = runBlocking {
        publish("next", "de_de" to """{"liquidbounce.test":"Hallo"}""")
        session().sync("de_de")
        publish("next", "de_de" to """{"liquidbounce.test":"Servus"}""")
        val source = session()

        assertTrue(source.sync("de_de"))

        assertEquals(mapOf("liquidbounce.test" to "Servus"), source.load("de_de"))
    }

    @Test
    fun `a language published since the last session is listed after a refresh`() = runBlocking {
        publish("next", "de_de" to "{}")
        session().sync("de_de")
        publish("next", "de_de" to "{}", "fr_fr" to "{}")
        val source = session()

        assertEquals(listOf("de_de"), source.codes)
        assertTrue(source.refresh())
        assertEquals(listOf("de_de", "fr_fr"), source.codes)
        assertFalse(source.refresh())
    }

    @Test
    fun `a translation that does not match its checksum is not stored`() = runBlocking {
        publish("next", "de_de" to """{"liquidbounce.test":"Hallo"}""")
        host["next/de_de.json"] = """{"liquidbounce.test":"Tampered"}""".toByteArray()
        val source = session()

        source.sync("de_de")

        assertNull(source.load("de_de"))
        assertFalse(root.resolve("next/de_de.json").exists())
    }

    @Test
    fun `file names reaching outside the cache folder are not listed`() = runBlocking {
        host["next/index.json"] =
            """{"languages":[{"minecraft":"de_de","file":"../de_de.json","sha256":""}]}""".toByteArray()
        val source = session()

        source.sync("de_de")

        assertEquals(emptyList(), source.codes)
    }

    @Test
    fun `published file names are accepted`() {
        for (name in listOf("de_de.json", "zh_cn.json", "en_pt.json", "uk_ua.json")) {
            assertTrue(isPlainFileName(name), name)
        }
    }

    @Test
    fun `file names reaching outside the cache folder are rejected`() {
        for (name in listOf("", ".", "..", "../de.json", "lang/de.json", "..\\de.json", "C:de.json", "/etc/passwd")) {
            assertFalse(isPlainFileName(name), name)
        }
    }

}
