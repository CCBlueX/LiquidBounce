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
package net.ccbluex.liquidbounce.gametest

import net.ccbluex.gametest.harness.GameTestScope
import net.minecraft.core.BlockPos
import net.minecraft.world.level.block.Block

fun GameTestScope.awaitBlocks(
    what: String,
    positions: Collection<BlockPos>,
    block: Block,
    timeout: Int = 400,
) {
    try {
        awaitClient(what, timeout) { mc ->
            val level = checkNotNull(mc.level)
            positions.all { level.getBlockState(it).block == block }
        }
    } catch (error: AssertionError) {
        val actual = client { mc -> positions.associateWith { mc.level?.getBlockState(it) } }
        throw AssertionError("$what: $actual", error)
    }
}

fun GameTestScope.checkAir(what: String, positions: Collection<BlockPos>) {
    val occupied = client { mc ->
        val level = checkNotNull(mc.level)
        positions.filter { !level.getBlockState(it).isAir }.associateWith { level.getBlockState(it) }
    }
    check(occupied.isEmpty()) { "$what: $occupied" }
}

fun GameTestScope.checkBlock(what: String, pos: BlockPos, block: Block) {
    val actual = client { mc -> checkNotNull(mc.level).getBlockState(pos) }
    check(actual.block == block) { "$what: $pos is $actual" }
}
