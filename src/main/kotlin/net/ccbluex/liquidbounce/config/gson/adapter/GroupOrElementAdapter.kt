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

package net.ccbluex.liquidbounce.config.gson.adapter

import com.google.gson.JsonDeserializationContext
import com.google.gson.JsonDeserializer
import com.google.gson.JsonElement
import com.google.gson.JsonParseException
import com.google.gson.JsonPrimitive
import com.google.gson.JsonSerializationContext
import com.google.gson.JsonSerializer
import com.google.gson.reflect.TypeToken
import net.ccbluex.liquidbounce.config.types.list.ElementGroup
import net.ccbluex.liquidbounce.config.types.list.GroupOrElement
import java.lang.reflect.ParameterizedType
import java.lang.reflect.Type
import java.lang.reflect.WildcardType

object GroupOrElementAdapter : JsonSerializer<GroupOrElement<*, *>>, JsonDeserializer<GroupOrElement<*, *>> {

    override fun serialize(src: GroupOrElement<*, *>, typeOfSrc: Type, context: JsonSerializationContext): JsonElement =
        when (src) {
            is GroupOrElement.Group -> JsonPrimitive(src.group.key)
            is GroupOrElement.Element -> context.serialize(src.element)
        }

    override fun deserialize(
        json: JsonElement,
        typeOfT: Type,
        context: JsonDeserializationContext,
    ): GroupOrElement<*, *> {
        val type = if (typeOfT is WildcardType) typeOfT.upperBounds.first() else typeOfT
        val (groupType, elementType) = (type as ParameterizedType).actualTypeArguments
            .map { TypeToken.get(it).rawType }
        val key = json.asString

        return if (key.startsWith('#')) {
            val group = groupType.enumConstants.orEmpty().firstOrNull { (it as ElementGroup).key == key }
                ?: throw JsonParseException("Unknown group $key")

            GroupOrElement.Group(group as ElementGroup)
        } else {
            GroupOrElement.Element(context.deserialize<Any>(json, elementType))
        }
    }

}
