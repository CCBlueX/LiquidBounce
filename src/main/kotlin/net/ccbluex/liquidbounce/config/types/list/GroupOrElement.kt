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

package net.ccbluex.liquidbounce.config.types.list

import com.google.common.base.CaseFormat
import net.minecraft.world.item.Item

interface ElementGroup : Tagged {
    val icon: Item

    val key: String
        get() = "#" + CaseFormat.UPPER_CAMEL.to(CaseFormat.LOWER_UNDERSCORE, tag)
}

sealed interface GroupOrElement<out G : ElementGroup, out E> {
    data class Group<G : ElementGroup>(val group: G) : GroupOrElement<G, Nothing>

    data class Element<E>(val element: E) : GroupOrElement<Nothing, E>
}
