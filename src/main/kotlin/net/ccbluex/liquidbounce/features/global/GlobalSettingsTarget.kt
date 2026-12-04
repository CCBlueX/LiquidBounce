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

package net.ccbluex.liquidbounce.features.global

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonPrimitive
import net.ccbluex.fastutil.enumSetAllOf
import net.ccbluex.fastutil.enumSetOf
import net.ccbluex.liquidbounce.config.types.group.ValueGroup
import net.ccbluex.liquidbounce.utils.combat.TargetCriteria
import net.ccbluex.liquidbounce.utils.combat.Targets

object GlobalSettingsTarget : ValueGroup(
    name = "Targets",
    aliases = listOf("Enemies")
) {

    private val default = enumSetOf(
        Targets.PLAYERS,
        Targets.HOSTILE,
        Targets.ANGERABLE,
        Targets.WATER_CREATURE,
        Targets.INVISIBLE,
    )

    internal val combat =
        TargetCriteria(this, "Combat", default, choices = enumSetAllOf<Targets>().apply { remove(Targets.SELF) })

    internal val visual = TargetCriteria(this, "Visual", default, choices = enumSetAllOf())

    override fun prepareDeserialize(jsonObject: JsonObject) {
        for (stored in jsonObject.getAsJsonArray("value")) {
            val values = stored.asJsonObject["value"] as? JsonArray ?: continue
            for (index in 0 until values.size()) {
                val category = Targets.entries.find { it.tag == values[index].asString } ?: continue
                values.set(index, JsonPrimitive(category.key))
            }
        }
    }
}
