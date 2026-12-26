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
package net.ccbluex.liquidbounce.utils.clicking

import com.google.gson.JsonObject
import net.ccbluex.liquidbounce.config.gson.fileGson
import net.ccbluex.liquidbounce.config.gson.util.string
import net.ccbluex.liquidbounce.config.types.group.Mode
import net.ccbluex.liquidbounce.config.types.group.ModeValueGroup

internal class ClickTechnique(
    override val parent: ModeValueGroup<*>,
    name: String,
    timing: ClickTiming,
    maxCps: Int? = null,
) : Mode(name), ClickTiming by timing {

    val cps = maxCps?.let { intRange("CPS", 11..14, 1..it, "clicks") }

}

internal fun ModeValueGroup<ClickTechnique>.migrateFrom(clicker: JsonObject) {
    val values = clicker.getAsJsonArray("value")
    fun take(name: String) = values.map { it.asJsonObject }.find { it.string("name") == name }?.also(values::remove)

    val cps = take("CPS") ?: return
    modes.forEach { it.cps?.deserializeFrom(fileGson, cps["value"]) }
    setByString(if (take("Technique")?.string("value") == "Constant") "Constant" else "Human")
}
