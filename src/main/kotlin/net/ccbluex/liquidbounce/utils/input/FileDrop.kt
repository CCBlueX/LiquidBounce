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

package net.ccbluex.liquidbounce.utils.input

import net.ccbluex.liquidbounce.event.EventManager
import net.ccbluex.liquidbounce.event.events.FileDropEvent
import net.ccbluex.liquidbounce.utils.client.mc
import net.ccbluex.liquidbounce.utils.kotlin.drainToList
import org.lwjgl.sdl.SDLEvents
import org.lwjgl.sdl.SDL_Event

class FileDrop {
    private val paths = ArrayList<String>()

    fun handle(event: SDL_Event) {
        when (event.type()) {
            SDLEvents.SDL_EVENT_DROP_BEGIN -> paths.clear()
            SDLEvents.SDL_EVENT_DROP_FILE -> event.drop().dataString()?.let(paths::add)
            SDLEvents.SDL_EVENT_DROP_COMPLETE -> {
                if (paths.isEmpty()) {
                    return
                }
                val drop = FileDropEvent(paths.drainToList(), event.drop().x().toDouble(), event.drop().y().toDouble())
                mc.execute { EventManager.callEvent(drop) }
            }
        }
    }
}
