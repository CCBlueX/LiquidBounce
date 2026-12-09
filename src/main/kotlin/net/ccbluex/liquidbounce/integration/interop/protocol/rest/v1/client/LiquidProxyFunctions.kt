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
import net.ccbluex.liquidbounce.api.core.httpException
import net.ccbluex.liquidbounce.api.services.auth.isInvalidGrant
import net.ccbluex.liquidbounce.event.events.NotificationEvent.Severity
import net.ccbluex.liquidbounce.features.misc.proxy.liquidproxy.LiquidProxy
import net.ccbluex.liquidbounce.features.misc.proxy.liquidproxy.LiquidProxyException
import net.ccbluex.liquidbounce.integration.interop.badRequest
import net.ccbluex.liquidbounce.integration.interop.protocol.rest.v1.game.ServerIcons
import net.ccbluex.liquidbounce.integration.interop.serviceUnavailable
import net.ccbluex.liquidbounce.lang.translation
import net.ccbluex.liquidbounce.utils.client.logger
import net.ccbluex.liquidbounce.utils.client.mc
import net.ccbluex.liquidbounce.utils.client.notification
import net.ccbluex.proxymanager.liquidproxy.ApiException
import net.ccbluex.proxymanager.liquidproxy.Connection
import net.ccbluex.proxymanager.liquidproxy.Location
import net.ccbluex.proxymanager.liquidproxy.Network
import net.ccbluex.proxymanager.minecraft.liquidproxy.LiquidProxy as Mod
import net.ccbluex.proxymanager.minecraft.liquidproxy.LiquidProxyException as Refusal
import net.ccbluex.proxymanager.minecraft.liquidproxy.account.Plan
import net.ccbluex.proxymanager.minecraft.liquidproxy.catalog.Catalog
import net.ccbluex.proxymanager.minecraft.liquidproxy.catalog.LocationStatus
import java.io.IOException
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
            this is Refusal -> text(
                when (this) {
                    is Refusal.NotSignedIn -> "liquidbounce.liquidproxy.error.enrolling"
                    is Refusal.InactivePlan -> "liquidbounce.liquidproxy.error.inactive"
                    is Refusal.UnknownLocation -> "liquidbounce.liquidproxy.error.unknownLocation"
                    is Refusal.NoSavedIp -> "liquidbounce.liquidproxy.error.noSavedIp"
                }
            )
            this is ApiException && status == HttpStatusCode.Unauthorized.value ||
                http?.isInvalidGrant == true -> text("liquidbounce.liquidproxy.error.loginExpired")
            this is ApiException -> text("liquidbounce.liquidproxy.error.status", status)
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

private class Notice(val title: String, val text: String)

private fun notice(key: String, vararg args: Any?) = Notice(text(key), text("$key.text", *args))

private class NetworkInfo(network: Network) {
    val code = network.code
    val name = network.name
}

private class State(
    val status: String,
    val notice: Notice?,
    val networks: List<NetworkInfo> = emptyList(),
    val network: String? = null,
    val connected: String? = LiquidProxy.connected,
    val location: String? = LiquidProxy.location,
)

private val Plan.State.status
    get() = when (this) {
        Plan.State.SignedOut -> "SIGNED_OUT"
        Plan.State.Loading, Plan.State.Unreachable -> "UNREACHABLE"
        Plan.State.NoSubscription -> "NO_SUBSCRIPTION"
        Plan.State.Expired -> "EXPIRED"
        Plan.State.Unavailable -> "UNAVAILABLE"
        is Plan.State.Active -> "ACTIVE"
    }

private val LONG_DATE = DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withZone(ZoneId.systemDefault())

private suspend fun ApplicationCall.respondState() {
    if (LiquidProxy.account == null) {
        return respond(State("SIGNED_OUT", notice("liquidbounce.liquidproxy.loggedOut")))
    }

    val core = LiquidProxy.signIn()
    val subscription = attempt { core.plan.refresh() }.getOrElse {
        val notice = Notice(text("liquidbounce.liquidproxy.unreachable"), it.reason)
        return respond(State("UNREACHABLE", notice))
    }

    val state = core.plan.state.value
    val notice = when (state) {
        Plan.State.NoSubscription -> notice("liquidbounce.liquidproxy.subscription.none")
        Plan.State.Expired -> notice(
            "liquidbounce.liquidproxy.subscription.ended",
            subscription?.let { LONG_DATE.format(it.accessUntil) },
        )
        Plan.State.Unavailable -> notice("liquidbounce.liquidproxy.subscription.unavailable")
        else -> null
    }

    respond(State(
        state.status,
        notice,
        networks = subscription?.let { core.catalog.networks.value.map(::NetworkInfo) }.orEmpty(),
        network = subscription?.let { core.catalog.chosenNetwork.value.code },
    ))
}

private fun Route.getState() = get {
    call.respondState()
}

private fun Route.putSettings() = put("/settings") {
    data class Settings(val network: String)

    val settings = call.receive<Settings>()
    announce {
        val catalog = LiquidProxy.signIn().catalog
        val network = catalog.networks.value.find { it.code == settings.network }
        if (network == null || !catalog.chooseNetwork(network.usernameSuffix)) {
            throw LiquidProxyException("liquidbounce.liquidproxy.error.network")
        }
        null
    }
    call.respondState()
}

private fun Route.postConnect() = post("/connect") {
    data class ConnectRequest(val location: String)

    val body = call.receive<ConnectRequest>()
    announce {
        val location = LiquidProxy.connect(body.location)
        text("liquidbounce.liquidproxy.connected", location.name)
    }
    call.respondState()
}

private fun Route.postDisconnect() = post("/disconnect") {
    announce {
        if (LiquidProxy.disconnect()) text("liquidbounce.liquidproxy.disconnected") else null
    }
    call.respondState()
}

private class LocationInfo(location: Location, catalog: Catalog) {
    val code = location.code
    val name = location.name
    val latitude = location.latitude
    val longitude = location.longitude
    val latency = catalog.ping(location)?.inWholeMilliseconds
    val status: LocationStatus = catalog.status(location)
}

private fun Route.getLocations() = get("/locations") {
    call.respondOrUnavailable {
        val catalog = Mod.catalog
        catalog.refresh()
        catalog.locations.value.ifEmpty { throw IOException("No LiquidProxy locations") }
            .map { location -> LocationInfo(location, catalog) }
    }
}

private class ConnectionInfo(connection: Connection, val icon: String?, val canChangeIp: Boolean) {
    val id = connection.id.toString()
    val player = connection.player.orEmpty()
    val server = connection.rootHost
    val country = connection.exit?.country
    val ipType = connection.exit?.ipType
    val connected = connection.connected
    val startedAt = connection.startedAt.toEpochMilli()
    val endedAt = (connection.endedAt ?: connection.lastSeenAt).takeUnless { connection.connected }?.toEpochMilli()
}

private suspend fun ApplicationCall.respondConnections() = respondOrUnavailable {
    val connections = LiquidProxy.signIn().connections
    connections.list().map { connection ->
        ConnectionInfo(connection, ServerIcons.of(connection.host), connections.canChangeIp(connection))
    }
}

private fun Route.getConnections() = get("/connections") {
    call.respondConnections()
}

private suspend fun ApplicationCall.connectionId() =
    parameters["id"]?.let { runCatching { UUID.fromString(it) }.getOrNull() } ?: badRequest("Missing connection")

private fun Route.postEndConnection() = post("/connections/{id}/end") {
    val id = call.connectionId()
    announce {
        LiquidProxy.signIn().connections.end(id)
        text("liquidbounce.liquidproxy.sessionEnded")
    }
    call.respondConnections()
}

private fun Route.postNewIp() = post("/connections/{id}/new-ip") {
    val id = call.connectionId()
    announce {
        val core = LiquidProxy.signIn()
        val connection = core.api.connection(id)
        core.connections.changeIp(id)
        text("liquidbounce.liquidproxy.newIp", connection.player.orEmpty(), connection.rootHost)
    }
    call.respondConnections()
}

internal fun Route.liquidProxyRoutes() = route("/liquidproxy") {
    getState()
    putSettings()
    postConnect()
    postDisconnect()
    getLocations()
    getConnections()
    postEndConnection()
    postNewIp()
}
