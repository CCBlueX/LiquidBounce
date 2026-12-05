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
import net.ccbluex.liquidproxy.minecraft.network.ProxySelector
import net.ccbluex.liquidproxy.minecraft.LiquidProxy as LiquidProxyMod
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
        ProxySelector.current = ProxySelector { host -> currentProxy?.server() ?: LiquidProxyMod.routing.select(host) }
    }

    /**
     * Validate if [proxy] is working by sending a query-request to our Minecraft Ping Server.
     * This eliminates proxy that only work for HTTP(S) connections.
     *
     * This function also automatically adds the proxy to our list, if [index] is not provided; a proxy that is
     * already in the list is updated instead.
     * If [index] is provided, it will swap out the proxy at that index with the new one.
     * If [checkOnly] is true, we will skip adding the proxy to our list.
     */
    fun validateProxy(proxy: Proxy, index: Int? = null, checkOnly: Boolean = false) = proxy.check(
        success = { proxy ->
            logger.info("Successfully checked proxy [${proxy.host}:${proxy.port}]")
            EventManager.callEvent(ProxyCheckResultEvent(proxy = proxy))

            if (checkOnly) {
                return@check
            }

            val saved = index ?: proxies.indexOfFirst { entry -> entry.isSameAs(proxy) }.takeIf { it >= 0 }
            val isConnected = saved != null && this@ProxyManager.proxy == proxies[saved]
            if (saved != null) {
                if (index == null) {
                    proxy.favorite = proxies[saved].favorite
                }
                proxies[saved] = proxy
            } else {
                proxies.add(proxy)
            }
            ConfigSystem.store(this)

            if (isConnected) {
                this@ProxyManager.proxy = proxy
            }
        },
        failure = {
            logger.error("Failed to check proxy", it)
            EventManager.callEvent(ProxyCheckResultEvent(proxy, error = it.message ?: "Unknown error"))
        }
    )

    /**
     * Handles proxy validation connections.
     */
    @Suppress("unused")
    private val connectionTicker = handler<GameTickEvent> {
        clientConnections.removeIf {
            if (it.isConnected) {
                it.tick()
                true
            } else {
                false
            }
        }
    }

}
