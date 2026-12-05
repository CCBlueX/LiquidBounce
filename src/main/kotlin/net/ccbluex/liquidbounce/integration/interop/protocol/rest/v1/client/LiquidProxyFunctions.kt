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
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.route
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.future.await
import net.ccbluex.liquidbounce.api.core.httpException
import net.ccbluex.liquidbounce.api.services.auth.isInvalidGrant
import net.ccbluex.liquidbounce.event.events.NotificationEvent.Severity
import net.ccbluex.liquidbounce.features.misc.proxy.liquidproxy.LiquidProxy
import net.ccbluex.liquidbounce.features.misc.proxy.liquidproxy.LiquidProxyException
import net.ccbluex.liquidbounce.features.misc.proxy.liquidproxy.isActive
import net.ccbluex.liquidbounce.features.misc.proxy.liquidproxy.isExpired
import net.ccbluex.liquidbounce.features.misc.proxy.liquidproxy.matches
import net.ccbluex.liquidbounce.integration.interop.badRequest
import net.ccbluex.liquidbounce.integration.interop.protocol.rest.v1.game.ServerIcons
import net.ccbluex.liquidbounce.integration.interop.serviceUnavailable
import net.ccbluex.liquidbounce.lang.translation
import net.ccbluex.liquidbounce.utils.client.logger
import net.ccbluex.liquidbounce.utils.client.mc
import net.ccbluex.liquidbounce.utils.client.notification
import net.ccbluex.liquidproxy.api.ApiException
import net.ccbluex.liquidproxy.api.Location
import net.ccbluex.liquidproxy.api.Network
import net.ccbluex.liquidproxy.api.Session
import java.io.IOException
import java.time.Duration
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.UUID

/*
 * LiquidProxy endpoints. The theme words nothing itself: the state brings a notice when LiquidProxy can't be
 * used, a change answers with what it changed, and a notification says how it went.
 */

private fun text(key: String, vararg args: Any?) = translation(key, *args).string

private inline fun <T> attempt(block: () -> T): Result<T> = runCatching(block).onFailure { e ->
    if (e is CancellationException) {
        throw e
    }
    logger.warn("LiquidProxy: $e")
}

private val Throwable.reason: String
    get() {
        val http = httpException
        return when {
            this is LiquidProxyException -> message.orEmpty()
            this is ApiException && status() == HttpStatusCode.Unauthorized.value ||
                http?.isInvalidGrant == true -> text("liquidbounce.liquidproxy.error.loginExpired")
            this is ApiException -> text("liquidbounce.liquidproxy.error.status", status())
            http != null -> text("liquidbounce.liquidproxy.error.status", http.code)
            this is IOException -> text("liquidbounce.liquidproxy.error.offline")
            else -> toString()
        }
    }

private suspend fun announce(change: suspend () -> String?) {
    val (message, severity) = attempt { change() }
        .fold({ it to Severity.SUCCESS }, { it.reason to Severity.ERROR })

    if (message != null) {
        mc.execute { notification("LiquidProxy", message, severity) }
    }
}

private suspend inline fun <reified T : Any> ApplicationCall.respondOrUnavailable(read: () -> T) =
    respond(attempt(read).getOrElse { serviceUnavailable(it.reason) })

private enum class Status { LOGGED_OUT, UNREACHABLE, NO_SUBSCRIPTION, EXPIRED, UNAVAILABLE, ACTIVE }

private class Notice(val title: String, val text: String)

private fun notice(key: String, vararg args: Any?) = Notice(text(key), text("$key.text", *args))

private class NetworkInfo(network: Network) {
    val code: String = network.code()
    val name: String = network.name()
}

private class State(
    val status: Status,
    val notice: Notice?,
    val networks: List<NetworkInfo> = emptyList(),
    val network: String? = null,
    val connected: String? = LiquidProxy.connected,
    val location: String? = LiquidProxy.location,
)

private val LONG_DATE = DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withZone(ZoneId.systemDefault())

private suspend fun ApplicationCall.respondState() {
    if (LiquidProxy.account == null) {
        return respond(State(Status.LOGGED_OUT, notice("liquidbounce.liquidproxy.loggedOut")))
    }

    val entitlement = attempt { LiquidProxy.entitlement() }.getOrElse {
        val notice = Notice(text("liquidbounce.liquidproxy.unreachable"), it.reason)
        return respond(State(Status.UNREACHABLE, notice))
    }

    val (status, notice) = when {
        entitlement == null -> Status.NO_SUBSCRIPTION to notice("liquidbounce.liquidproxy.subscription.none")
        entitlement.isActive -> Status.ACTIVE to null
        entitlement.isExpired -> Status.EXPIRED to
            notice("liquidbounce.liquidproxy.subscription.ended", LONG_DATE.format(entitlement.accessUntil()))
        else -> Status.UNAVAILABLE to notice("liquidbounce.liquidproxy.subscription.unavailable")
    }

    respond(State(
        status,
        notice,
        networks = entitlement?.let { LiquidProxy.networks(it).map(::NetworkInfo) }.orEmpty(),
        network = LiquidProxy.network.takeIf { entitlement != null },
    ))
}

private fun Route.getState() = get {
    call.respondState()
}

private fun Route.putSettings() = put("/settings") {
    data class Settings(val network: String)

    val settings = call.receive<Settings>()
    announce {
        LiquidProxy.configure(settings.network)
        null
    }
    call.respondState()
}

private fun Route.postConnect() = post("/connect") {
    data class ConnectRequest(val location: String)

    val body = call.receive<ConnectRequest>()
    announce {
        val location = LiquidProxy.connect(body.location)
        text("liquidbounce.liquidproxy.connected", location.name())
    }
    call.respondState()
}

private fun Route.postDisconnect() = post("/disconnect") {
    announce {
        if (LiquidProxy.disconnect()) text("liquidbounce.liquidproxy.disconnected") else null
    }
    call.respondState()
}

private enum class LocationStatus { ONLINE, MAINTENANCE, UNREACHABLE }

private class LocationInfo(location: Location, pings: Map<String, Duration>?) {
    val code: String = location.code()
    val name: String = location.name()
    val latitude = location.latitude()
    val longitude = location.longitude()
    val latency = pings?.get(code)?.toMillis()
    val status = when {
        location.maintenance() -> LocationStatus.MAINTENANCE
        pings != null && latency == null -> LocationStatus.UNREACHABLE
        else -> LocationStatus.ONLINE
    }
}

private fun Route.getLocations() = get("/locations") {
    call.respondOrUnavailable {
        val locations = LiquidProxy.locations().ifEmpty { throw IOException("No LiquidProxy locations") }
        val pings = LiquidProxy.pings
        locations.map { location -> LocationInfo(location, pings) }
    }
}

private class SessionInfo(session: Session, val icon: String?, val canChangeIp: Boolean) {
    val id = session.id().toString()
    val player = session.player().orEmpty()
    val server: String = session.rootHost()
    val country = session.exitCountry()
    val ipType = session.ipType()
    val connected = session.connected()
    val startedAt = session.startedAt().toEpochMilli()
    val endedAt = (session.endedAt() ?: session.lastSeenAt()).takeUnless { session.connected() }?.toEpochMilli()
}

private suspend fun ApplicationCall.respondSessions() = respondOrUnavailable {
    val stickyExits = LiquidProxy.api.stickyExits().await().toMutableList()

    LiquidProxy.api.sessions(20).await().map { session ->
        SessionInfo(session, ServerIcons.of(session.host()), canChangeIp = stickyExits.removeIf { it.matches(session) })
    }
}

private fun Route.getSessions() = get("/sessions") {
    call.respondSessions()
}

private suspend fun ApplicationCall.sessionId() =
    parameters["id"]?.let { runCatching { UUID.fromString(it) }.getOrNull() } ?: badRequest("Missing session")

private fun Route.postEndSession() = post("/sessions/{id}/end") {
    val id = call.sessionId()
    announce {
        LiquidProxy.end(id)
        text("liquidbounce.liquidproxy.sessionEnded")
    }
    call.respondSessions()
}

private fun Route.postNewIp() = post("/sessions/{id}/new-ip") {
    val id = call.sessionId()
    announce {
        val session = LiquidProxy.changeIp(id)
        text("liquidbounce.liquidproxy.newIp", session.player().orEmpty(), session.rootHost())
    }
    call.respondSessions()
}

internal fun Route.liquidProxyRoutes() = route("/liquidproxy") {
    getState()
    putSettings()
    postConnect()
    postDisconnect()
    getLocations()
    getSessions()
    postEndSession()
    postNewIp()
}
