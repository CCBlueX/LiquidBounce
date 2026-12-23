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

package net.ccbluex.liquidbounce.deeplearn.motion

import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EntityTypes
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items

internal enum class EntityClass {
    NONE,
    PLAYER,
    ARROW,
    ENDER_PEARL,
    POTION,
    THROWABLE,
    RESOURCE,
    ITEM;

    val isItem get() = this == RESOURCE || this == ITEM

    companion object {

        fun of(entity: Entity): EntityClass = when (entity.type) {
            EntityTypes.ARROW, EntityTypes.SPECTRAL_ARROW, EntityTypes.TRIDENT -> ARROW
            EntityTypes.ENDER_PEARL -> ENDER_PEARL
            EntityTypes.SPLASH_POTION, EntityTypes.LINGERING_POTION -> POTION
            EntityTypes.SNOWBALL, EntityTypes.EGG, EntityTypes.WIND_CHARGE, EntityTypes.FIREBALL,
            EntityTypes.SMALL_FIREBALL, EntityTypes.TNT -> THROWABLE
            else -> if (entity is ItemEntity) of(entity.item) else NONE
        }

        fun of(stack: ItemStack): EntityClass = when (stack.item) {
            Items.IRON_INGOT, Items.GOLD_INGOT, Items.DIAMOND, Items.EMERALD, Items.IRON_NUGGET, Items.GOLD_NUGGET,
            Items.RAW_IRON, Items.RAW_GOLD, Items.NETHERITE_INGOT, Items.NETHERITE_SCRAP -> RESOURCE
            else -> ITEM
        }
    }
}
