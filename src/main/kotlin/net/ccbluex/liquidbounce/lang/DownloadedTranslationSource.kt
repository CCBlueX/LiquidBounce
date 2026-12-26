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

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.ccbluex.liquidbounce.LiquidBounce
import net.ccbluex.liquidbounce.api.core.HttpClient
import net.ccbluex.liquidbounce.api.core.HttpMethod
import net.ccbluex.liquidbounce.api.core.orNotFound
import net.ccbluex.liquidbounce.config.ConfigSystem
import net.ccbluex.liquidbounce.config.gson.util.readJson
import net.ccbluex.liquidbounce.utils.client.logger
import net.ccbluex.liquidbounce.utils.io.atomicWrite
import net.ccbluex.liquidbounce.utils.io.digest
import net.ccbluex.liquidbounce.utils.kotlin.handleUnrecoverable
import org.apache.commons.codec.digest.DigestUtils.sha256Hex
import java.nio.file.Files
import java.nio.file.Path
import java.util.HexFormat
import kotlin.io.path.createParentDirectories
import kotlin.io.path.isReadable
import kotlin.io.path.isRegularFile
import kotlin.io.path.readBytes
import kotlin.io.path.writeBytes

internal class DownloadedTranslationSource(
    private val root: () -> Path = { ConfigSystem.rootFolder.toPath().resolve("translations") },
    private val version: () -> String = { LiquidBounce.clientVersion },
    private val fetch: suspend (channel: String, file: String) -> ByteArray? = ::hostedFile,
) : TranslationManager.TranslationSource {

    private class Entry(val minecraft: String, val file: String, val sha256: String)

    private class Index(val languages: List<Entry>)

    private class Channel(val name: String, val languages: List<Entry>)

    @Volatile
    private var channel: Channel? = null

    @Volatile
    private var isFetched = false

    private fun folder(channel: String) = root().resolve(channel)

    private val Path.isReadableFile: Boolean get() = isRegularFile() && isReadable()

    private fun channel() = channel ?: cachedChannel().also { channel = it }

    private fun cachedChannel(): Channel {
        val name = version().takeIf { folder(it).resolve("index.json").isReadableFile } ?: NEXT
        val languages = runCatching {
            folder(name).resolve("index.json").takeIf { it.isReadableFile }?.let { parse(Files.readString(it)) }
        }.onFailure { logger.error("Failed to read the cached translation index", it) }.getOrNull()

        return Channel(name, languages.orEmpty())
    }

    private fun parse(json: String) = json.readJson<Index>().languages.filter { language ->
        isPlainFileName(language.file).also { isPlain ->
            if (!isPlain) {
                logger.warn("Ignoring translation file ${language.file}")
            }
        }
    }

    private fun find(code: String) = channel().languages.firstOrNull { it.minecraft.equals(code, true) }

    val codes get() = channel().languages.map(Entry::minecraft)

    fun has(code: String) = find(code) != null

    override fun load(code: String): Map<String, String>? {
        val language = find(code) ?: return null
        return folder(channel().name).resolve(language.file)
            .takeIf { it.isReadableFile }
            ?.readJson<HashMap<String, String>>()
    }

    suspend fun refresh(): Boolean = withContext(Dispatchers.IO) {
        !isFetched && runCatching { fetchIndex() }.handleUnrecoverable()
            .onFailure { logger.warn("Failed to fetch the translation index, using the cache", it) }
            .getOrDefault(false)
    }

    suspend fun download(code: String): Boolean = withContext(Dispatchers.IO) {
        val language = find(code) ?: return@withContext false
        val file = folder(channel().name).resolve(language.file)
        if (file.isReadableFile && HexFormat.of().formatHex(file.digest("SHA-256")) == language.sha256) {
            return@withContext false
        }

        runCatching {
            val bytes = checkNotNull(fetch(channel().name, language.file)) { "${language.file} is not published" }
            check(sha256Hex(bytes) == language.sha256) { "${language.file} does not match its checksum" }
            write(file, bytes)
        }.handleUnrecoverable().onFailure {
            logger.warn("Failed to download the $code translation", it)
        }.isSuccess
    }

    private suspend fun fetchIndex(): Boolean {
        val version = version()
        val published = if (version != "unofficial") fetch(version, "index.json") else null
        val name = if (published != null) version else NEXT
        val json = published ?: checkNotNull(fetch(NEXT, "index.json")) { "No translations are published" }
        val file = folder(name).resolve("index.json")
        val isChanged = name != channel().name || !file.isReadableFile || !file.readBytes().contentEquals(json)

        channel = Channel(name, parse(json.decodeToString()))
        write(file, json)
        isFetched = true
        return isChanged
    }

    private fun write(file: Path, bytes: ByteArray) {
        file.createParentDirectories().atomicWrite {
            it.writeBytes(bytes)
        }
    }

}

private const val HOST = "https://i18n.liquidbounce.net/liquidbounce"
private const val NEXT = "next"

private suspend fun hostedFile(channel: String, file: String): ByteArray? = orNotFound {
    HttpClient.request("$HOST/$channel/$file", HttpMethod.GET).use { it.body.bytes() }
}

internal fun isPlainFileName(name: String) = name.matches(Regex("[A-Za-z0-9][A-Za-z0-9._-]*"))
