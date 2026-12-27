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
package net.ccbluex.liquidbounce.integration.backend.browser

import net.ccbluex.liquidbounce.features.addon.AddonApi
import net.ccbluex.liquidbounce.integration.backend.BrowserTexture
import net.ccbluex.liquidbounce.integration.backend.input.InputListener

/**
 * Browser interface for web content rendering and interaction
 */
@AddonApi
interface Browser : AutoCloseable {

    val isInitialized: Boolean

    /**
     * Whether this browser keeps its cookies and storage to itself, in memory.
     */
    val isIncognito: Boolean

    val state: BrowserState
    var viewport: BrowserViewport
    val inputListener: InputListener? get() = null
    var visible: Boolean
    var priority: Short

    /**
     * Current URL of the browser
     */
    var url: String

    /**
     * Current browser texture for rendering
     */
    val texture: BrowserTexture?

    /**
     * Reloads the page ignoring cache
     */
    fun forceReload()

    /**
     * Reloads the current page
     */
    fun reload()

    /**
     * Navigate forward in history
     */
    fun goForward()

    /**
     * Navigate back in history
     */
    fun goBack()

    /**
     * Updates browser dimensions and properties
     */
    fun update(width: Int = viewport.width, height: Int = viewport.height)

    /**
     * Invalidates the browser texture, forcing a redraw
     */
    fun invalidate()

    /**
     * String representation of the Browser Instance
     */
    override fun toString(): String

}
