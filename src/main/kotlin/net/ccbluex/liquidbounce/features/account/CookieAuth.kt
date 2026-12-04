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
import java.io.IOException
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.concurrent.TimeUnit
import net.lenni0451.commons.httpclient.HttpClient as MinecraftAuthHttpClient

private const val BROWSER_USER_AGENT =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:128.0) Gecko/20100101 Firefox/128.0"
private const val MAX_AUTH_HOPS = 10

private val FORM_REGEX = Regex("<form\\b[^>]*>([\\s\\S]*?)</form>", RegexOption.IGNORE_CASE)
private val ACTION_REGEX = Regex("\\saction=[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)
private val METHOD_REGEX = Regex("\\smethod=[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)
private val INPUT_REGEX = Regex("<input\\b[^>]*>", RegexOption.IGNORE_CASE)
private val ATTR_REGEX = Regex("\\s([a-zA-Z_:][-a-zA-Z0-9_:.]*)=[\"']([^\"']*)[\"']")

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

    val accessTokenParam = finalRedirect.fragment.orEmpty()
        .split('&')
        .firstNotNullOfOrNull { pair ->
            val eq = pair.indexOf('=')
            if (eq > 0 && pair.substring(0, eq) == "accessToken") {
                URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8)
            } else {
                null
            }
        }
        ?: throw IOException("Missing SISU accessToken in redirect")

    val identityToken = extractXblIdentityToken(accessTokenParam)
    return exchangeXboxTokenForMinecraft(client, identityToken)
}

internal fun extractXblIdentityToken(base64Payload: String): String {
    val normalized = base64Payload.replace('-', '+').replace('_', '/')
    val padded = normalized.padEnd((normalized.length + 3) / 4 * 4, '=')
    val decoded = Base64.getDecoder().decode(padded).toString(StandardCharsets.UTF_8)
    val array = JsonParser.parseString(decoded).asJsonArray

    return array.firstNotNullOfOrNull { element ->
        val obj = element.asJsonObject
        if (obj.get("Item1")?.asString != "rp://api.minecraftservices.com/") {
            return@firstNotNullOfOrNull null
        }
        val item2 = obj.getAsJsonObject("Item2") ?: return@firstNotNullOfOrNull null
        val token = item2.get("Token")?.asString ?: return@firstNotNullOfOrNull null
        val uhs = item2.getAsJsonObject("DisplayClaims")
            ?.getAsJsonArray("xui")
            ?.firstOrNull()
            ?.asJsonObject
            ?.get("uhs")
            ?.asString
            ?: return@firstNotNullOfOrNull null
        "XBL3.0 x=$uhs;$token"
    } ?: throw IOException("SISU payload does not contain a Minecraft XSTS token")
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
    val formTag = FORM_REGEX.find(html)?.value ?: return null
    val actionRaw = ACTION_REGEX.find(formTag)?.groupValues?.get(1) ?: return null
    val actionUrl = baseUrl.resolve(decodeHtmlEntities(actionRaw)) ?: return null
    val isGet = METHOD_REGEX.find(formTag)?.groupValues?.get(1)?.equals("GET", ignoreCase = true) == true

    val fields = INPUT_REGEX.findAll(formTag).mapNotNull { input ->
        val attrs = ATTR_REGEX.findAll(input.value).associate {
            it.groupValues[1].lowercase() to decodeHtmlEntities(it.groupValues[2])
        }
        attrs["name"]?.let { it to attrs["value"].orEmpty() }
    }.toList()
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

private fun decodeHtmlEntities(value: String): String = value
    .replace("&amp;", "&")
    .replace("&#x2f;", "/", ignoreCase = true)
    .replace("&#x3a;", ":", ignoreCase = true)
    .replace("&#x3d;", "=", ignoreCase = true)
    .replace("&#x26;", "&", ignoreCase = true)
    .replace("&quot;", "\"")
    .replace("&#39;", "'")

private fun createCookieHttpClient(cookies: List<BrowserCookie>): OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(15, TimeUnit.SECONDS)
    .readTimeout(15, TimeUnit.SECONDS)
    .writeTimeout(15, TimeUnit.SECONDS)
    .followRedirects(false)
    .followSslRedirects(false)
    .cookieJar(InMemoryCookieJar(cookies))
    .build()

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
