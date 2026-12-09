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

package net.ccbluex.liquidbounce.integration.theme.component

import com.google.gson.JsonObject
import net.ccbluex.liquidbounce.config.gson.accessibleInteropGson
import net.ccbluex.liquidbounce.features.addon.AddonApi
import net.ccbluex.liquidbounce.integration.theme.component.components.NativeHudComponent
import net.ccbluex.liquidbounce.integration.theme.component.components.WebHudComponent
import net.ccbluex.liquidbounce.utils.render.Alignment
import java.util.UUID
import java.util.function.Supplier

abstract class HudComponentFactory {

    abstract val name: String
    abstract val enabled: Boolean
    abstract val singleton: Boolean

    /**
     * Factory for creating components from JSON deserialization.
     *
     * @param name Component name
     * @param description Short description of the component
     * @param enabled Whether the component is enabled
     * @param alignment JSON alignment data
     * @param tweaks Optional tweaks array
     * @param values Optional values array
     */
    class JsonHudComponentFactory(
        override val name: String,
        private val description: String?,
        override val enabled: Boolean,
        override val singleton: Boolean,
        private val alignment: JsonObject,
        private val tweaks: Set<HudComponentTweak>?,
        private val values: Array<JsonObject>?
    ) : HudComponentFactory() {

        override fun createComponent(): WebHudComponent = WebHudComponent(
            name,
            enabled,
            accessibleInteropGson.fromJson(alignment, Alignment::class.java),
            tweaks.orEmpty(),
            values ?: emptyArray(),
            description ?: "",
        )

    }

    /**
     * Factory for creating native components from a function.
     *
     * @param name Component name
     * @param enabled Whether the component is enabled
     * @param function Function producing the component
     */
    @AddonApi
    class NativeHudComponentFactory @JvmOverloads constructor(
        override val name: String,
        override val enabled: Boolean = false,
        override val singleton: Boolean = false,
        val description: String = "",
        private val function: Supplier<out NativeHudComponent>
    ) : HudComponentFactory() {
        val id: UUID = UUID.randomUUID()

        override fun createComponent() = function.get()
    }

    /**
     * Creates the component instance.
     *
     * @return Component instance
     */
    abstract fun createComponent(): HudComponent
}
