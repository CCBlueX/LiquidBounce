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

import net.ccbluex.liquidbounce.utils.math.minus
import net.minecraft.core.BlockPos
import net.minecraft.world.item.component.SwingAnimation
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.Vec3
import java.util.UUID

internal class PlayerActions {

    private class Swing(val tick: Int, val isHoldingBlock: Boolean)

    private class Placement(val tick: Int, val pos: Vec3)

    private val swings = hashMapOf<UUID, Swing>()
    private val placements = ArrayDeque<Placement>()
    private var blockHolders = emptySet<UUID>()
    private var tick = 0

    fun changeBlock(pos: BlockPos, oldState: BlockState, newState: BlockState) {
        if (oldState.isReplacedByPlacing && !newState.isReplacedByPlacing) {
            placements += Placement(tick, Vec3.atCenterOf(pos))
        }
    }

    fun tick(players: List<PlayerTick>, swung: Collection<UUID>): List<PlayerTick> {
        val holders = players.filter { it.isHoldingBlock }.mapTo(hashSetOf()) { it.id }
        swung.forEach { swings[it] = Swing(tick, it in blockHolders || it in holders) }
        blockHolders = holders

        val placing = hashSetOf<UUID>()
        placements.removeAll { placement ->
            tick - placement.tick > 4 || players.placerOf(placement.pos)?.let { placing.add(it.id) } != null
        }

        val duration = SwingAnimation.DEFAULT.duration()
        return players.map { player ->
            val age = swings[player.id]?.let { tick - it.tick } ?: duration
            player.copy(
                swing = (1.0f - age / duration.toFloat()).coerceAtLeast(0.0f),
                flags = player.flags or
                    (if (age == 0) PlayerFlag.SWINGING.bit else 0) or
                    (if (player.id in placing) PlayerFlag.PLACING_BLOCK.bit else 0),
            )
        }.also { tick++ }
    }

    private fun List<PlayerTick>.placerOf(pos: Vec3) = filter { player ->
        val swing = swings[player.id]
        val offset = pos - player.eyePos
        swing != null && tick - swing.tick <= 2 && (swing.isHoldingBlock || player.isHoldingBlock) &&
            offset.normalize().dot(Vec3.directionFromRotation(player.xRot, player.yRot)) > 0.3 &&
            offset.lengthSqr() < 5.5 * 5.5
    }.minByOrNull { it.eyePos.distanceToSqr(pos) }

    private val PlayerTick.isHoldingBlock
        get() = mainHand == HeldItemClass.BLOCK || offHand == HeldItemClass.BLOCK ||
            mainHand == HeldItemClass.TNT_OR_MACE

    @Suppress("DEPRECATION")
    private val BlockState.isReplacedByPlacing get() = isAir || liquid()
}
