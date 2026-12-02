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
package net.ccbluex.liquidbounce

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import net.ccbluex.liquidbounce.api.core.HttpClient
import net.ccbluex.liquidbounce.api.core.ioScope
import net.ccbluex.liquidbounce.api.core.renderScope
import net.ccbluex.liquidbounce.event.EventManager
import net.ccbluex.liquidbounce.event.events.ClientShutdownEvent
import net.ccbluex.liquidbounce.event.events.ClientStartEvent
import net.ccbluex.liquidbounce.event.events.SessionEvent
import net.ccbluex.liquidbounce.features.misc.SelfDestruct
import net.ccbluex.liquidbounce.render.splash.Splash
import net.ccbluex.liquidbounce.utils.client.error.ErrorScreen
import net.ccbluex.liquidbounce.utils.client.mc
import net.ccbluex.liquidbounce.utils.kotlin.Minecraft
import net.ccbluex.modloader.api.LoadedMod
import net.ccbluex.modloader.api.RuntimeMod
import net.minecraft.client.gui.screens.TitleScreen
import net.minecraft.server.packs.resources.ReloadableResourceManager

/**
 * Starts the client when ModLoader loads it into a running game, whose [net.minecraft.client.Minecraft]
 * constructor already ran past the mixins that start it at launch, and takes all of it out again on unload.
 */
class LateStart : RuntimeMod {

    override fun load(mod: LoadedMod) {
        LiquidBounce.hasStartedLate = true
        try {
            start()
        } catch (e: Throwable) {
            // ModLoader takes a failed load out without unloading it
            runCatching(::unload).onFailure(e::addSuppressed)
            throw e
        }
    }

    private fun start() {
        // At launch the client turns an automatic GUI scale into 2 on the first read, before the window opens
        mc.options.guiScale()
        mc.resizeGui()
        EventManager.callEvent(SessionEvent(mc.user))
        EventManager.callEvent(ClientStartEvent)
        // The game already runs the mixins, so the managers and modules have to exist when this returns: the
        // immediate dispatcher runs the initializer here up to its first wait, the rest follows on the render thread
        val initialization = LiquidBounce.initializeClient(Dispatchers.Default, Dispatchers.Minecraft.immediate)
        // Throws what failed so far, which refuses the load
        initialization.getNow(null)
        // For the reload listeners registered on start
        initialization.thenRunAsync({
            if (LiquidBounce.isInitialized) {
                mc.reloadResourcePacks()
            }
        }, mc)
    }

    override fun unload() {
        ErrorScreen.dismiss()
        EventManager.callEvent(ClientShutdownEvent)
        // Events stay off after a self-destruct
        LiquidBounce.shutdownClient()

        SelfDestruct.isDestructed = true
        val classLoader = javaClass.classLoader
        if (mc.gui.overlay()?.javaClass?.classLoader == classLoader) {
            mc.gui.setOverlay(null)
        }
        SelfDestruct.restoreVanilla()
        if (mc.gui.screen()?.javaClass?.classLoader == classLoader) {
            mc.gui.setScreen(if (mc.level == null) TitleScreen() else null)
        }
        Splash.release()
        SelfDestruct.removeTraces()
        SelfDestruct.disableModules()

        (mc.resourceManager as? ReloadableResourceManager)?.listeners?.removeIf {
            it.javaClass.classLoader == classLoader
        }
        ioScope.cancel()
        renderScope.cancel()
        HttpClient.shutdown()
    }

}
