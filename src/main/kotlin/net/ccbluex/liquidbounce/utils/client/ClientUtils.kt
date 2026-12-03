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
package net.ccbluex.liquidbounce.utils.client

import com.mojang.blaze3d.Blaze3D
import net.ccbluex.liquidbounce.LiquidBounce.CLIENT_NAME
import net.ccbluex.liquidbounce.features.addon.AddonApi
import net.ccbluex.liquidbounce.utils.client.NullableBypass.mc
import net.fabricmc.loader.api.FabricLoader
import org.apache.logging.log4j.LogManager
import org.apache.logging.log4j.Logger
import java.net.URI

/**
 * Get a [Logger] with client name prefix
 */
internal fun clientLogger(name: String): Logger = LogManager.getLogger("$CLIENT_NAME/$name")

val logger: Logger = LogManager.getLogger(CLIENT_NAME)

@AddonApi
val inGame: Boolean
    get() = mc()?.let { mc -> mc.player != null && mc.level != null } == true

inline val clientStartDurationMs: Long
    get() = System.currentTimeMillis() - mc.clientStartTimeMs

val isLunarClient: Boolean = FabricLoader.getInstance().javaClass.name.startsWith("com.moonsworth.")

/**
 * Open uri in browser
 */
fun browseUrl(url: String) = Blaze3D.openUri(URI(url))

/**
 * Get environment variable or system property.
 */
fun env(name: String, property: String) =
    (System.getenv(name) ?: System.getProperty(property))?.takeIf { string -> string.isNotBlank() }
