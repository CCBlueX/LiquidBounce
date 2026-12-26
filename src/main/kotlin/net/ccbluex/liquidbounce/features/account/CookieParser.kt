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

import com.google.gson.JsonElement
import com.google.gson.JsonParser
import it.unimi.dsi.fastutil.io.FastByteArrayInputStream
import net.ccbluex.liquidbounce.utils.io.isZipArchive
import java.util.zip.ZipInputStream

internal const val MAX_COOKIE_FILE_BYTES = 10 * 1024 * 1024

internal data class BrowserCookie(
    val domain: String,
    val path: String,
    val secure: Boolean,
    val expires: Long,
    val hostOnly: Boolean,
    val name: String,
    val value: String,
)

internal fun parseCookieFile(fileName: String, bytes: ByteArray): List<Pair<String, List<BrowserCookie>>> {
    if (fileName.endsWith(".zip", ignoreCase = true) || bytes.isZipArchive()) {
        return parseZipCookies(bytes)
    }

    val cookies = parseCookieText(bytes.decodeToString())
    return if (cookies.isEmpty()) emptyList() else listOf(fileName to cookies)
}

internal fun parseCookieText(text: String): List<BrowserCookie> {
    val trimmed = text.trim()
    return when {
        trimmed.isEmpty() -> emptyList()
        trimmed.startsWith('[') -> parseJsonCookies(trimmed)
        else -> trimmed.lines().mapNotNull(::parseNetscapeLine)
    }
}

private fun parseZipCookies(bytes: ByteArray): List<Pair<String, List<BrowserCookie>>> {
    val result = mutableListOf<Pair<String, List<BrowserCookie>>>()
    var totalRead = 0
    ZipInputStream(FastByteArrayInputStream(bytes)).use { zis ->
        while (totalRead < MAX_COOKIE_FILE_BYTES) {
            val entry = zis.nextEntry ?: break
            val entryName = entry.name.substringAfterLast('/')
            if (!entry.isDirectory && isSupportedCookieFileName(entryName)) {
                val entryBytes = zis.readNBytes(MAX_COOKIE_FILE_BYTES - totalRead)
                totalRead += entryBytes.size
                val cookies = parseCookieText(entryBytes.decodeToString())
                if (cookies.isNotEmpty()) {
                    result += entryName to cookies
                }
            }
            zis.closeEntry()
        }
    }
    return result
}

private fun isSupportedCookieFileName(name: String): Boolean =
    name.endsWith(".txt", ignoreCase = true) || name.endsWith(".json", ignoreCase = true)

private fun parseNetscapeLine(rawLine: String): BrowserCookie? {
    val trimmed = rawLine.trim()
    val line = when {
        trimmed.isEmpty() -> return null
        trimmed.startsWith("#HttpOnly_", ignoreCase = true) -> trimmed.substring("#HttpOnly_".length)
        trimmed.startsWith("#") -> return null
        else -> trimmed
    }

    val parts = line.split('\t')
    if (parts.size < 7) {
        return null
    }
    val name = parts[5].trim()
    val value = parts[6].trim()
    if (name.isEmpty() || value.isEmpty() || value == "Disabled") {
        return null
    }

    return BrowserCookie(
        domain = parts[0].trim(),
        path = parts[2].trim().ifEmpty { "/" },
        secure = parts[3].trim().equals("TRUE", ignoreCase = true),
        expires = parts[4].trim().toLongOrNull() ?: 0L,
        hostOnly = !parts[1].trim().equals("TRUE", ignoreCase = true),
        name = name,
        value = value,
    )
}

private fun parseJsonCookies(text: String): List<BrowserCookie> {
    val parsed: JsonElement = runCatching { JsonParser.parseString(text) }.getOrNull() ?: return emptyList()
    if (!parsed.isJsonArray) {
        return emptyList()
    }
    return parsed.asJsonArray.mapNotNull(::parseJsonCookie)
}

private fun parseJsonCookie(element: JsonElement): BrowserCookie? {
    if (!element.isJsonObject) {
        return null
    }
    val obj = element.asJsonObject
    val domain = obj.get("domain")?.asString?.trim().orEmpty()
    val name = obj.get("name")?.asString?.trim().orEmpty()
    val value = obj.get("value")?.asString?.trim().orEmpty()
    if (domain.isEmpty() || name.isEmpty() || value.isEmpty() || value == "Disabled") {
        return null
    }

    val expires = obj.get("expirationDate")?.asDouble?.toLong()
        ?: obj.get("expires")?.asLong
        ?: 0L
    return BrowserCookie(
        domain = domain,
        path = obj.get("path")?.asString?.trim().orEmpty().ifEmpty { "/" },
        secure = obj.get("secure")?.asBoolean == true,
        expires = expires,
        hostOnly = obj.get("hostOnly")?.asBoolean ?: !domain.startsWith("."),
        name = name,
        value = value,
    )
}
