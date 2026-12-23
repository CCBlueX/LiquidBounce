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

import net.ccbluex.liquidbounce.utils.io.resourceToString
import net.minecraft.commands.arguments.blocks.BlockStateParser
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.Vec3
import java.util.UUID

internal fun fixture(name: String): List<List<String>> =
    resourceToString("/deeplearn/motion/$name.txt").lines().filter { it.isNotEmpty() }.map { it.split(' ') }

internal fun uuid(id: Int) = UUID(0L, id.toLong())

internal fun blockState(name: String): BlockState =
    BlockStateParser.parseForBlock(BuiltInRegistries.BLOCK, name, false).blockState()

internal fun playerTick(
    id: Int,
    pos: Vec3,
    yRot: Float = 0.0f,
    xRot: Float = 0.0f,
    isSneaking: Boolean = false,
    isOnGround: Boolean = false,
    mainHand: HeldItemClass = HeldItemClass.NONE,
) = PlayerTick(
    id = uuid(id),
    pos = pos,
    yRot = yRot,
    xRot = xRot,
    swing = 0.0f,
    hurt = 0.0f,
    armor = 0.0f,
    flags = (if (isSneaking) PlayerFlag.SNEAKING.bit else 0) or (if (isOnGround) PlayerFlag.ON_GROUND.bit else 0),
    mainHand = mainHand,
    offHand = HeldItemClass.NONE,
)
