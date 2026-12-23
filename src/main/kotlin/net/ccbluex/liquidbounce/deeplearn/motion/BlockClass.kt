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

import net.minecraft.core.BlockPos
import net.minecraft.world.level.EmptyBlockGetter
import net.minecraft.world.level.block.BasePressurePlateBlock
import net.minecraft.world.level.block.BedBlock
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.DoorBlock
import net.minecraft.world.level.block.FenceBlock
import net.minecraft.world.level.block.FenceGateBlock
import net.minecraft.world.level.block.LadderBlock
import net.minecraft.world.level.block.ScaffoldingBlock
import net.minecraft.world.level.block.ShulkerBoxBlock
import net.minecraft.world.level.block.SlabBlock
import net.minecraft.world.level.block.StairBlock
import net.minecraft.world.level.block.TrapDoorBlock
import net.minecraft.world.level.block.VineBlock
import net.minecraft.world.level.block.WallBlock
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.properties.SlabType
import net.minecraft.world.level.material.Fluids

internal enum class BlockClass {
    AIR,
    FULL,
    BOTTOM_SLAB,
    TOP_SLAB,
    STAIRS,
    FENCE,
    ICE,
    SOUL_SAND,
    PRESSURE_PLATE,
    DOOR,
    CLIMBABLE,
    WATER,
    COBWEB,
    HAZARD,
    LAVA,
    OBSIDIAN,
    WORKSTATION,
    STORAGE,
    IRON_OR_GOLD,
    DIAMOND,
    EMERALD,
    BED,
    ITEM,
    RESOURCE,
    PLAYER;

    companion object {

        fun of(state: BlockState): BlockClass = when (state.block) {
            is BedBlock -> BED
            Blocks.EMERALD_BLOCK, Blocks.EMERALD_ORE, Blocks.DEEPSLATE_EMERALD_ORE -> EMERALD
            Blocks.DIAMOND_BLOCK, Blocks.DIAMOND_ORE, Blocks.DEEPSLATE_DIAMOND_ORE -> DIAMOND
            Blocks.IRON_BLOCK, Blocks.RAW_IRON_BLOCK, Blocks.IRON_ORE, Blocks.DEEPSLATE_IRON_ORE,
            Blocks.GOLD_BLOCK, Blocks.RAW_GOLD_BLOCK, Blocks.GOLD_ORE, Blocks.DEEPSLATE_GOLD_ORE -> IRON_OR_GOLD
            Blocks.CHEST, Blocks.TRAPPED_CHEST, Blocks.ENDER_CHEST, Blocks.BARREL, is ShulkerBoxBlock -> STORAGE
            Blocks.CRAFTING_TABLE, Blocks.FURNACE, Blocks.BLAST_FURNACE, Blocks.SMOKER, Blocks.ANVIL,
            Blocks.CHIPPED_ANVIL, Blocks.DAMAGED_ANVIL, Blocks.ENCHANTING_TABLE, Blocks.BREWING_STAND -> WORKSTATION
            Blocks.OBSIDIAN, Blocks.CRYING_OBSIDIAN, Blocks.BEDROCK, Blocks.REINFORCED_DEEPSLATE -> OBSIDIAN
            Blocks.CACTUS, Blocks.SWEET_BERRY_BUSH, Blocks.FIRE, Blocks.SOUL_FIRE, Blocks.MAGMA_BLOCK,
            Blocks.CAMPFIRE, Blocks.SOUL_CAMPFIRE -> HAZARD
            Blocks.COBWEB -> COBWEB
            else -> when {
                state.fluidState.type.isSame(Fluids.WATER) -> WATER
                state.fluidState.type.isSame(Fluids.LAVA) -> LAVA
                else -> ofTerrain(state)
            }
        }

        private fun ofTerrain(state: BlockState): BlockClass = when (state.block) {
            is LadderBlock, is VineBlock, is ScaffoldingBlock, Blocks.WEEPING_VINES, Blocks.WEEPING_VINES_PLANT,
            Blocks.TWISTING_VINES, Blocks.TWISTING_VINES_PLANT, Blocks.CAVE_VINES, Blocks.CAVE_VINES_PLANT -> CLIMBABLE
            is DoorBlock, is TrapDoorBlock, is FenceGateBlock -> DOOR
            is BasePressurePlateBlock -> PRESSURE_PLATE
            Blocks.SOUL_SAND, Blocks.SOUL_SOIL -> SOUL_SAND
            Blocks.ICE, Blocks.PACKED_ICE, Blocks.BLUE_ICE, Blocks.FROSTED_ICE -> ICE
            is FenceBlock, is WallBlock -> FENCE
            is StairBlock -> STAIRS
            is SlabBlock -> when (state.getValue(SlabBlock.TYPE)) {
                SlabType.BOTTOM -> BOTTOM_SLAB
                SlabType.TOP -> TOP_SLAB
                SlabType.DOUBLE -> FULL
            }
            else -> if (state.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).isEmpty) AIR else FULL
        }
    }
}
