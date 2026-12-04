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
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import net.raphimc.minecraftauth.msa.model.MsaApplicationConfig
import net.raphimc.minecraftauth.msa.model.MsaToken
import net.raphimc.minecraftauth.msa.request.MsaAuthCodeTokenRequest
import net.raphimc.minecraftauth.msa.service.MsaAuthService
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream
import net.lenni0451.commons.httpclient.HttpClient as MinecraftAuthHttpClient

private const val BROWSER_USER_AGENT =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:128.0) Gecko/20100101 Firefox/128.0"
private const val MAX_AUTH_HOPS = 10
internal const val MAX_COOKIE_FILE_BYTES = 10 * 1024 * 1024

private val FORM_REGEX = Regex("<form\\b[^>]*>([\\s\\S]*?)</form>", RegexOption.IGNORE_CASE)
private val ACTION_REGEX = Regex("\\saction=[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)
private val METHOD_REGEX = Regex("\\smethod=[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)
private val INPUT_REGEX = Regex("<input\\b[^>]*>", RegexOption.IGNORE_CASE)
private val ATTR_REGEX = Regex("\\s([a-zA-Z_:][-a-zA-Z0-9_:.]*)=[\"']([^\"']*)[\"']")

data class BrowserCookie(
    val domain: String,
    val path: String,
    val secure: Boolean,
    val expires: Long,
    val name: String,
    val value: String,
)

internal class CookieMsaAuthService(
    httpClient: MinecraftAuthHttpClient,
    applicationConfig: MsaApplicationConfig,
    private val cookies: List<BrowserCookie>,
) : MsaAuthService(httpClient, applicationConfig) {

    override fun acquireToken(): MsaToken {
        val config = if (applicationConfig.redirectUri == null) {
            applicationConfig.withRedirectUri(applicationConfig.environment.nativeClientUrl)
        } else {
            applicationConfig
        }
        val client = createCookieHttpClient(cookies)
        val authorizeUrl = config.environment.authorizeUrl.toHttpUrl().newBuilder().apply {
            config.authCodeParameters.forEach { (key, value) -> addQueryParameter(key, value) }
        }.build()

        val redirectUrl = followUntilRedirect(client, authorizeUrl) { location ->
            location.queryParameter("code") != null
        } ?: throw IOException("Microsoft authorization did not return a code")

        val code = redirectUrl.queryParameter("code")
            ?: throw IOException("Microsoft authorization redirect is missing code")

        return httpClient.executeAndHandle(MsaAuthCodeTokenRequest(config, code))
    }

}

internal fun parseCookieFile(fileName: String, bytes: ByteArray): List<Pair<String, List<BrowserCookie>>> {
    if (isZipArchive(fileName, bytes)) {
        return parseZipCookies(bytes)
    }

    val cookies = parseCookieText(bytes.toString(StandardCharsets.UTF_8))
    return if (cookies.isEmpty()) emptyList() else listOf(fileName to cookies)
}

internal fun parseCookieText(text: String): List<BrowserCookie> {
    val trimmed = text.trim()
    if (trimmed.isEmpty()) {
        return emptyList()
    }
    if (trimmed.startsWith("[")) {
        return parseJsonCookies(trimmed)
    }
    return parseNetscapeCookies(trimmed)
}

internal fun authenticateWithCookies(cookies: List<BrowserCookie>): MinecraftAccount {
    val msaResult = runCatching { MicrosoftAccount.buildFromCookies(cookies) }
    if (msaResult.isSuccess) {
        return msaResult.getOrThrow()
    }

    val sisuResult = runCatching { SessionAccount.fromToken(acquireSisuMinecraftToken(cookies)) }
    if (sisuResult.isSuccess) {
        return sisuResult.getOrThrow()
    }

    val msaError = msaResult.exceptionOrNull()?.message
    val sisuError = sisuResult.exceptionOrNull()?.message
    throw IOException(sisuError ?: msaError ?: "Cookie sign-in failed")
}

internal fun acquireSisuMinecraftToken(cookies: List<BrowserCookie>): String {
    val client = createCookieHttpClient(cookies)
    val sisuStartUrl = (
        "https://sisu.xboxlive.com/connect/XboxLive/" +
            "?state=login" +
            "&cobrandId=8058f65d-ce06-4c30-9559-473c9275a65d" +
            "&tid=896928775" +
            "&ru=https://www.minecraft.net/en-us/login" +
            "&aid=1142970254"
        ).toHttpUrl()

    val finalRedirect = followUntilRedirect(client, sisuStartUrl) { location ->
        location.host == "www.minecraft.net" && location.fragment?.contains("accessToken=") == true
    } ?: throw IOException("Cookies are expired or require interactive sign-in")

    val accessTokenParam = extractFragmentParam(finalRedirect.fragment.orEmpty(), "accessToken")
        ?: throw IOException("Missing SISU accessToken in redirect")

    val identityToken = extractXblIdentityToken(accessTokenParam)
    return exchangeXboxTokenForMinecraft(client, identityToken)
}

internal fun extractXblIdentityToken(base64Payload: String): String {
    val normalized = base64Payload.replace('-', '+').replace('_', '/')
    val padded = normalized.padEnd((normalized.length + 3) / 4 * 4, '=')
    val decoded = Base64.getDecoder().decode(padded).toString(StandardCharsets.UTF_8)
    val array = JsonParser.parseString(decoded).asJsonArray

    for (element in array) {
        val obj = element.asJsonObject
        val relyingParty = obj.get("Item1")?.asString ?: continue
        if (relyingParty != "rp://api.minecraftservices.com/") {
            continue
        }

        val item2 = obj.getAsJsonObject("Item2") ?: continue
        val token = item2.get("Token")?.asString ?: continue
        val uhs = item2.getAsJsonObject("DisplayClaims")
            ?.getAsJsonArray("xui")
            ?.firstOrNull()
            ?.asJsonObject
            ?.get("uhs")
            ?.asString
            ?: continue

        return "XBL3.0 x=$uhs;$token"
    }

    throw IOException("SISU payload does not contain a Minecraft XSTS token")
}

private fun exchangeXboxTokenForMinecraft(client: OkHttpClient, identityToken: String): String {
    val payload = JsonObject().apply {
        addProperty("identityToken", identityToken)
        addProperty("platform", "WEB")
        addProperty("ensureLegacyEnabled", true)
    }.toString()
    val request = Request.Builder()
        .url("https://api.minecraftservices.com/authentication/login_with_xbox")
        .header("User-Agent", BROWSER_USER_AGENT)
        .header("Accept", "application/json")
        .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
        .build()

    client.newCall(request).execute().use { response ->
        val body = response.body.string()
        if (!response.isSuccessful) {
            throw IOException("Minecraft login failed with HTTP ${response.code}")
        }
        val json = JsonParser.parseString(body).asJsonObject
        return json.get("access_token")?.asString
            ?: throw IOException("Minecraft login response missing access_token")
    }
}

private fun followUntilRedirect(
    client: OkHttpClient,
    startUrl: HttpUrl,
    predicate: (HttpUrl) -> Boolean,
): HttpUrl? {
    var nextRequest = buildGetRequest(startUrl)

    repeat(MAX_AUTH_HOPS) {
        client.newCall(nextRequest).execute().use { response ->
            val currentUrl = response.request.url
            if (response.code in 300..399) {
                val location = response.header("Location") ?: return null
                val target = currentUrl.resolve(location) ?: return null
                if (predicate(target)) {
                    return target
                }
                nextRequest = buildGetRequest(target)
            } else {
                val form = extractAutoSubmitForm(response.body.string(), currentUrl) ?: return null
                nextRequest = form
            }
        }
    }

    return null
}

private fun buildGetRequest(url: HttpUrl): Request = Request.Builder()
    .url(url)
    .header("User-Agent", BROWSER_USER_AGENT)
    .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
    .header("Accept-Language", "en-US,en;q=0.9")
    .get()
    .build()

internal fun extractAutoSubmitForm(html: String, baseUrl: HttpUrl): Request? {
    val formMatch = FORM_REGEX.find(html) ?: return null
    val formTag = formMatch.value
    val actionRaw = ACTION_REGEX.find(formTag)?.groupValues?.get(1) ?: return null
    val actionUrl = baseUrl.resolve(decodeHtmlEntities(actionRaw)) ?: return null
    val isGet = METHOD_REGEX.find(formTag)?.groupValues?.get(1)?.equals("GET", ignoreCase = true) == true

    val fields = extractHiddenInputs(formTag)
    if (fields.isEmpty()) {
        return null
    }

    if (isGet) {
        val url = actionUrl.newBuilder().apply {
            fields.forEach { (k, v) -> addQueryParameter(k, v) }
        }.build()
        return buildGetRequest(url)
    }

    val formBody = FormBody.Builder().apply {
        fields.forEach { (k, v) -> add(k, v) }
    }.build()

    return Request.Builder()
        .url(actionUrl)
        .header("User-Agent", BROWSER_USER_AGENT)
        .header("Accept-Language", "en-US,en;q=0.9")
        .post(formBody)
        .build()
}

private fun extractHiddenInputs(formHtml: String): List<Pair<String, String>> {
    val result = mutableListOf<Pair<String, String>>()
    for (input in INPUT_REGEX.findAll(formHtml)) {
        val attrs = ATTR_REGEX.findAll(input.value).associate {
            it.groupValues[1].lowercase() to decodeHtmlEntities(it.groupValues[2])
        }
        val name = attrs["name"] ?: continue
        result += name to attrs["value"].orEmpty()
    }
    return result
}

private fun decodeHtmlEntities(value: String): String = value
    .replace("&amp;", "&")
    .replace("&#x2f;", "/", ignoreCase = true)
    .replace("&#x3a;", ":", ignoreCase = true)
    .replace("&#x3d;", "=", ignoreCase = true)
    .replace("&#x26;", "&", ignoreCase = true)
    .replace("&quot;", "\"")
    .replace("&#39;", "'")

private fun extractFragmentParam(fragment: String, key: String): String? {
    for (pair in fragment.split('&')) {
        val eq = pair.indexOf('=')
        if (eq <= 0) {
            continue
        }
        if (pair.substring(0, eq) == key) {
            return URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8)
        }
    }
    return null
}

private fun createCookieHttpClient(cookies: List<BrowserCookie>): OkHttpClient {
    val jar = InMemoryCookieJar(cookies)
    return OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .cookieJar(jar)
        .build()
}

private class InMemoryCookieJar(initial: List<BrowserCookie>) : CookieJar {

    private val store = mutableListOf<Cookie>()

    init {
        for (item in initial) {
            val cleanDomain = item.domain.trimStart('.')
            if (cleanDomain.isEmpty() || item.name.isEmpty()) {
                continue
            }
            val builder = Cookie.Builder()
                .name(item.name)
                .value(item.value)
                .domain(cleanDomain)
                .path(item.path.ifEmpty { "/" })
            if (item.secure) {
                builder.secure()
            }
            if (item.expires > 0L) {
                builder.expiresAt(item.expires * 1000L)
            }
            runCatching { store += builder.build() }
        }
    }

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        val now = System.currentTimeMillis()
        for (incoming in cookies) {
            store.removeAll { it.name == incoming.name && it.domain == incoming.domain && it.path == incoming.path }
            if (incoming.expiresAt > now) {
                store += incoming
            }
        }
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val now = System.currentTimeMillis()
        return store.filter { it.expiresAt > now && it.matches(url) }
    }

}

private fun isZipArchive(fileName: String, bytes: ByteArray): Boolean {
    if (fileName.endsWith(".zip", ignoreCase = true)) {
        return true
    }
    return bytes.size >= 4 &&
        bytes[0] == 0x50.toByte() &&
        bytes[1] == 0x4B.toByte() &&
        bytes[2] == 0x03.toByte() &&
        bytes[3] == 0x04.toByte()
}

private fun parseZipCookies(bytes: ByteArray): List<Pair<String, List<BrowserCookie>>> {
    val result = mutableListOf<Pair<String, List<BrowserCookie>>>()
    var totalRead = 0
    ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
        var entry = zis.nextEntry
        while (entry != null) {
            if (!entry.isDirectory) {
                val entryName = entry.name.substringAfterLast('/')
                val lower = entryName.lowercase()
                if (lower.endsWith(".txt") || lower.endsWith(".json")) {
                    val remaining = MAX_COOKIE_FILE_BYTES - totalRead
                    if (remaining <= 0) {
                        break
                    }
                    val entryBytes = zis.readNBytes(remaining)
                    totalRead += entryBytes.size
                    val cookies = parseCookieText(entryBytes.toString(StandardCharsets.UTF_8))
                    if (cookies.isNotEmpty()) {
                        result += entryName to cookies
                    }
                }
            }
            zis.closeEntry()
            entry = zis.nextEntry
        }
    }
    return result
}

private fun parseNetscapeCookies(text: String): List<BrowserCookie> {
    val cookies = mutableListOf<BrowserCookie>()
    for (rawLine in text.lineSequence()) {
        val trimmed = rawLine.trim()
        if (trimmed.isEmpty()) {
            continue
        }
        val line = if (trimmed.startsWith("#HttpOnly_", ignoreCase = true)) {
            trimmed.substring("#HttpOnly_".length)
        } else if (trimmed.startsWith("#")) {
            continue
        } else {
            trimmed
        }

        val parts = line.split('\t')
        if (parts.size < 7) {
            continue
        }
        val name = parts[5].trim()
        val value = parts[6].trim()
        if (name.isEmpty() || value.isEmpty() || value == "Disabled") {
            continue
        }

        cookies += BrowserCookie(
            domain = parts[0].trim(),
            path = parts[2].trim().ifEmpty { "/" },
            secure = parts[3].trim().equals("TRUE", ignoreCase = true),
            expires = parts[4].trim().toLongOrNull() ?: 0L,
            name = name,
            value = value,
        )
    }
    return cookies
}

private fun parseJsonCookies(text: String): List<BrowserCookie> {
    val parsed: JsonElement = runCatching { JsonParser.parseString(text) }.getOrNull() ?: return emptyList()
    if (!parsed.isJsonArray) {
        return emptyList()
    }

    val cookies = mutableListOf<BrowserCookie>()
    for (element in parsed.asJsonArray) {
        if (!element.isJsonObject) {
            continue
        }
        val obj = element.asJsonObject
        val domain = obj.get("domain")?.asString?.trim().orEmpty()
        val name = obj.get("name")?.asString?.trim().orEmpty()
        val value = obj.get("value")?.asString?.trim().orEmpty()
        if (domain.isEmpty() || name.isEmpty() || value.isEmpty() || value == "Disabled") {
            continue
        }

        val expires = obj.get("expirationDate")?.asDouble?.toLong()
            ?: obj.get("expires")?.asLong
            ?: 0L
        cookies += BrowserCookie(
            domain = domain,
            path = obj.get("path")?.asString?.trim().orEmpty().ifEmpty { "/" },
            secure = obj.get("secure")?.asBoolean == true,
            expires = expires,
            name = name,
            value = value,
        )
    }
    return cookies
}
