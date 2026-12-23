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

import net.ccbluex.liquidbounce.utils.item.getPotionEffects
import net.ccbluex.liquidbounce.utils.item.isFood
import net.minecraft.core.component.DataComponents
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.world.item.BlockItem
import net.minecraft.world.item.BowItem
import net.minecraft.world.item.BucketItem
import net.minecraft.world.item.CrossbowItem
import net.minecraft.world.item.EggItem
import net.minecraft.world.item.EnderpearlItem
import net.minecraft.world.item.FireChargeItem
import net.minecraft.world.item.FishingRodItem
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.item.PotionItem
import net.minecraft.world.item.ShieldItem
import net.minecraft.world.item.SnowballItem
import net.minecraft.world.item.WindChargeItem
import net.minecraft.world.level.material.Fluids

internal enum class HeldItemClass {
    NONE,
    BOW,
    CROSSBOW,
    FISHING_ROD,
    SHIELD,
    BLOCK,
    WATER_BUCKET,
    LAVA_BUCKET,
    GOOD_POTION,
    BAD_POTION,
    ENDER_PEARL,
    THROWABLE,
    FOOD,
    SWORD,
    AXE,
    MINING_TOOL,
    TNT_OR_MACE,
    ARMOR;

    companion object {

        fun of(stack: ItemStack): HeldItemClass = when (val item = stack.item) {
            is BowItem -> BOW
            is CrossbowItem -> CROSSBOW
            is FishingRodItem -> FISHING_ROD
            is ShieldItem -> SHIELD
            is BucketItem -> when (item.content) {
                Fluids.WATER -> WATER_BUCKET
                Fluids.LAVA -> LAVA_BUCKET
                else -> NONE
            }
            is PotionItem ->
                if (stack.getPotionEffects().all { it.effect.value().isBeneficial }) GOOD_POTION else BAD_POTION
            is EnderpearlItem -> ENDER_PEARL
            is EggItem, is SnowballItem, is WindChargeItem, is FireChargeItem -> THROWABLE
            Items.TNT, Items.FLINT_AND_STEEL, Items.MACE -> TNT_OR_MACE
            is BlockItem -> BLOCK
            else -> if (stack.isFood) FOOD else ofEquipment(stack)
        }

        private fun ofEquipment(stack: ItemStack): HeldItemClass {
            val name = BuiltInRegistries.ITEM.getKey(stack.item).path
            return when {
                name.endsWith("_sword") -> SWORD
                name.endsWith("_axe") -> AXE
                name.endsWith("_pickaxe") || name.endsWith("_shovel") || name.endsWith("_hoe") || name == "shears" ->
                    MINING_TOOL
                stack.has(DataComponents.EQUIPPABLE) -> ARMOR
                else -> NONE
            }
        }
    }
}
