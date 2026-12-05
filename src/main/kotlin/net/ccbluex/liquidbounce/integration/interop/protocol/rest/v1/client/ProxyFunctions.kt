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

@file:Suppress("TooManyFunctions")

package net.ccbluex.liquidbounce.integration.interop.protocol.rest.v1.client

import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.route
import kotlinx.coroutines.future.await
import net.ccbluex.liquidbounce.config.ConfigSystem
import net.ccbluex.liquidbounce.config.gson.interopGson
import net.ccbluex.liquidbounce.event.EventManager
import net.ccbluex.liquidbounce.event.events.ProxyCheckResultEvent
import net.ccbluex.liquidbounce.features.misc.proxy.Proxy
import net.ccbluex.liquidbounce.features.misc.proxy.ProxyManager
import net.ccbluex.liquidbounce.features.misc.proxy.indexOfSame
import net.ccbluex.liquidbounce.features.misc.proxy.toJson
import net.ccbluex.liquidbounce.integration.interop.forbidden
import net.ccbluex.liquidbounce.utils.client.logger
import net.ccbluex.liquidbounce.utils.client.mc
import java.util.concurrent.CompletableFuture

/**
 * Proxy endpoints
 */

// GET /api/v1/client/proxy
private fun Route.getProxyInfo() = get {
    ProxyManager.currentProxy?.let { proxy ->
        val id = onClient<Int> { ProxyManager.proxies.indexOfSame(proxy) }
        call.respond(proxy.toJson(id))
    } ?: call.respond(HttpStatusCode.NoContent)
}

// POST /api/v1/client/proxy
private fun Route.postProxy() = post {
    data class ProxyRequest(val id: Int)

    val body = call.receive<ProxyRequest>()

    val proxy = onClient<Proxy?> { ProxyManager.proxies.getOrNull(body.id)?.also { ProxyManager.proxy = it } }
    if (proxy == null) {
        call.forbidden("Invalid id")
    }
    call.respond(HttpStatusCode.NoContent)
}

// DELETE /api/v1/client/proxy
private fun Route.deleteProxy() = delete {
    onClient { ProxyManager.proxy = Proxy.NONE }
    call.respond(HttpStatusCode.NoContent)
}

// GET /api/v1/client/proxies
private fun Route.getProxies() = get {
    val proxies = onClient { ProxyManager.proxies.toList() }
    call.respond(proxies.mapIndexed { index, proxy -> proxy.toJson(index) })
}

// POST /api/v1/client/proxies/add
@Suppress("DestructuringDeclarationWithTooManyEntries")
private fun Route.postAddProxy() = post {
    data class ProxyRequest(
        val host: String,
        val port: Int,
        val username: String,
        val password: String,
        val type: Proxy.Type,
        val proxyLogin: Boolean,
        val proxyResourcePacks: Boolean,
        val proxyDns: Boolean
    )
    val (host, port, username, password, type, proxyLogin, proxyResourcePacks, proxyDns) =
        call.receive<ProxyRequest>()

    if (host.isBlank()) {
        call.forbidden("No host")
    }

    if (port !in Proxy.PORTS) {
        call.forbidden("Illegal port")
    }

    ProxyManager.validateProxy(Proxy(
        host, port, Proxy.credentials(username, password), type, proxyLogin,
        proxyResourcePacks, proxyDns
    ))
    call.respond(HttpStatusCode.NoContent)
}

// POST /api/v1/client/proxies/add/clipboard
private fun Route.postClipboardProxy() = post("/clipboard") {
    mc.execute {
        try {
            val clipboardText = mc.keyboardHandler.clipboard
            if (clipboardText.isBlank()) {
                // Nothing to import is a user mistake, not a failure worth a stack trace
                EventManager.callEvent(ProxyCheckResultEvent(
                    null,
                    error = "Clipboard is empty. Copy a proxy address before importing."
                ))
                return@execute
            }

            val proxy = try {
                Proxy.parse(clipboardText.trim())
            } catch (e: IllegalArgumentException) {
                throw IllegalArgumentException(
                    "Invalid proxy format. Use host:port, host:port:username:password, " +
                        "username:password:host:port, or username:password@host:port. " +
                        "IPv6 hosts require [brackets] and ports must be in 1..65535.",
                    e
                )
            }

            ProxyManager.validateProxy(proxy)
        } catch (e: Exception) {
            logger.error("Failed to add proxy from clipboard.", e)
            EventManager.callEvent(ProxyCheckResultEvent(null, error = e.message ?: "Unknown error"))
        }
    }

    call.respond(HttpStatusCode.NoContent)
}

// POST /api/v1/client/proxies/edit
@Suppress("DestructuringDeclarationWithTooManyEntries")
private fun Route.postEditProxy() = post("/edit") {
    data class ProxyRequest(
        val id: Int,
        val host: String,
        val port: Int,
        val type: Proxy.Type,
        val username: String,
        val password: String,
        val proxyLogin: Boolean,
        val proxyResourcePacks: Boolean,
        val proxyDns: Boolean
    )
    val (id, host, port, type, username, password, proxyLogin, proxyResourcePacks, proxyDns) =
        call.receive<ProxyRequest>()

    if (host.isBlank()) {
        call.forbidden("No host")
    }

    if (port !in Proxy.PORTS) {
        call.forbidden("Illegal port")
    }

    val original = onClient<Proxy?> { ProxyManager.proxies.getOrNull(id) } ?: call.forbidden("Invalid id")
    val proxy = Proxy(
        host, port, Proxy.credentials(username, password, original.credentials), type, proxyLogin,
        proxyResourcePacks, proxyDns
    )
    ProxyManager.validateProxy(proxy, original = original)
    call.respond(HttpStatusCode.NoContent)
}

// POST /api/v1/client/proxies/check
private fun Route.postCheckProxy() = post("/check") {
    data class ProxyRequest(val id: Int)

    val body = call.receive<ProxyRequest>()

    val proxy = onClient<Proxy?> { ProxyManager.proxies.getOrNull(body.id) } ?: call.forbidden("Invalid id")
    ProxyManager.validateProxy(proxy, checkOnly = true)
    call.respond(HttpStatusCode.NoContent)
}

// DELETE /api/v1/client/proxies/remove
private fun Route.deleteRemoveProxy() = delete("/remove") {
    data class ProxyRequest(val id: Int)

    val body = call.receive<ProxyRequest>()

    val removed = onClient<Proxy?> {
        ProxyManager.proxies.takeIf { body.id in it.indices }?.removeAt(body.id)?.also { removed ->
            if (removed.isSameAs(ProxyManager.proxy)) {
                ProxyManager.proxy = Proxy.NONE
            }
            ConfigSystem.store(ProxyManager)
        }
    }
    if (removed == null) {
        call.forbidden("Invalid id")
    }
    call.respond(HttpStatusCode.NoContent)
}

// PUT /api/v1/client/proxies/favorite
private fun Route.putFavoriteProxy() = put {
    data class ProxyRequest(val id: Int)

    val body = call.receive<ProxyRequest>()

    val proxy = onClient<Proxy?> {
        ProxyManager.proxies.getOrNull(body.id)?.also {
            it.favorite = true
            ConfigSystem.store(ProxyManager)
        }
    }
    if (proxy == null) {
        call.forbidden("Invalid id")
    }
    call.respond(HttpStatusCode.NoContent)
}

// DELETE /api/v1/client/proxies/favorite
private fun Route.deleteFavoriteProxy() = delete {
    data class ProxyRequest(val id: Int)

    val body = call.receive<ProxyRequest>()

    val proxy = onClient<Proxy?> {
        ProxyManager.proxies.getOrNull(body.id)?.also {
            it.favorite = false
            ConfigSystem.store(ProxyManager)
        }
    }
    if (proxy == null) {
        call.forbidden("Invalid id")
    }
    call.respond(HttpStatusCode.NoContent)
}

private suspend fun <T> onClient(block: () -> T): T = CompletableFuture.supplyAsync(block, mc).await()

internal fun Route.proxyRoutes() {
    route("/proxy") {
        getProxyInfo()
        postProxy()
        deleteProxy()
    }
    route("/proxies") {
        getProxies()
        route("/add") {
            postAddProxy()
            postClipboardProxy()
        }
        postEditProxy()
        postCheckProxy()
        deleteRemoveProxy()
        route("/favorite") {
            putFavoriteProxy()
            deleteFavoriteProxy()
        }
    }
}
