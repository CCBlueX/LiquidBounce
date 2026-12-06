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
package net.ccbluex.liquidbounce.features.misc.proxy

import net.ccbluex.liquidbounce.config.ConfigSystem
import net.ccbluex.liquidbounce.config.types.Config
import net.ccbluex.liquidbounce.config.types.ValueType
import net.ccbluex.liquidbounce.event.EventListener
import net.ccbluex.liquidbounce.event.EventManager
import net.ccbluex.liquidbounce.event.events.GameTickEvent
import net.ccbluex.liquidbounce.event.events.ProxyCheckResultEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.misc.proxy.liquidproxy.LiquidProxy
import net.ccbluex.liquidbounce.utils.client.clientLogger
import net.ccbluex.liquidbounce.utils.client.mc
import net.ccbluex.proxymanager.minecraft.network.ProxySelector
import net.ccbluex.proxymanager.minecraft.ProxyManager as ProxyManagerMod
import net.minecraft.network.Connection

/**
 * Proxy Manager
 *
 * Only supports SOCKS5 proxies.
 */
object ProxyManager : Config("proxy"), EventListener {

    private val logger = clientLogger("ProxyManager")

    var proxy by value("selectedProxy", Proxy.NONE, valueType = ValueType.PROXY).onChanged { selected ->
        if (selected.host.isNotBlank()) {
            LiquidProxy.disconnect()
        }
        ConfigSystem.store(this)
    }
    internal val proxies by list(name, mutableListOf<Proxy>(), valueType = ValueType.PROXY)

    /**
     * The proxy that is set in the current session and used for all server connections
     */
    val currentProxy
        get() = proxy.takeIf { proxy -> proxy.host.isNotBlank() && proxy.port > 0 }

    private val clientConnections = mutableListOf<Connection>()

    internal fun addClientConnection(connection: Connection) = mc.execute {
        clientConnections.add(connection)
    }

    init {
        ConfigSystem.root(this)
        ProxyManagerMod.selector = ProxySelector { host ->
            currentProxy?.server() ?: ProxyManagerMod.routing.select(host)
        }
    }

    /**
     * Validate if [proxy] is working by sending a query-request to our Minecraft Ping Server.
     * This eliminates proxy that only work for HTTP(S) connections.
     *
     * On success the proxy replaces the list entry that [isSameAs] [original] (or [proxy] itself),
     * or is added when there is none. An edited [original] that was removed in the meantime stays removed.
     * If [checkOnly] is true, we will skip adding the proxy to our list.
     */
    fun validateProxy(proxy: Proxy, original: Proxy? = null, checkOnly: Boolean = false) = proxy.check(
        success = { proxy ->
            logger.info("Successfully checked proxy [${proxy.host}:${proxy.port}]")
            mc.execute {
                if (!checkOnly) {
                    save(proxy, original)
                }
                EventManager.callEvent(ProxyCheckResultEvent(proxy.toJson(proxies.indexOfSame(proxy))))
            }
        },
        failure = {
            logger.error("Failed to check proxy", it)
            EventManager.callEvent(ProxyCheckResultEvent(proxy.toJson(-1), error = it.message ?: "Unknown error"))
        }
    )

    private fun save(proxy: Proxy, original: Proxy?) {
        val saved = proxies.indexOfSame(original ?: proxy).takeIf { it >= 0 }
        if (saved == null && original != null) {
            return
        }

        val isConnected = saved != null && this.proxy.isSameAs(proxies[saved])
        if (saved != null) {
            proxy.favorite = proxies[saved].favorite
            proxies[saved] = proxy
        } else {
            proxies.add(proxy)
        }
        ConfigSystem.store(this)

        if (isConnected) {
            this.proxy = proxy
        }
    }

    /**
     * Handles proxy validation connections.
     */
    @Suppress("unused")
    private val connectionTicker = handler<GameTickEvent> {
        clientConnections.removeIf {
            when {
                it.isConnecting -> false
                it.isConnected -> {
                    it.tick()
                    false
                }
                else -> {
                    it.handleDisconnection()
                    true
                }
            }
        }
    }

}
