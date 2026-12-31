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
package net.ccbluex.liquidbounce.features.module.modules.world.autofarm

import net.ccbluex.agent.skills.farm.Crops
import net.ccbluex.agent.v26_4_1.toAgent
import net.ccbluex.liquidbounce.utils.block.AbstractBlockLocationTracker
import net.ccbluex.liquidbounce.utils.block.state
import net.ccbluex.liquidbounce.utils.client.world
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.chunk.LevelChunk
import java.util.function.Predicate

object AutoFarmBlockTracker : AbstractBlockLocationTracker.State2BlockPos<AutoFarmTrackedState>(),
    Predicate<BlockState> {
    override val shouldCallRecordBlockOnChunkUpdate: Boolean
        get() = false

    /**
     * [net.minecraft.world.level.chunk.ChunkAccess.findBlocks] filters whole sections through
     * [net.minecraft.world.level.chunk.LevelChunkSection.maybeHas] before touching any block.
     */
    override fun chunkUpdate(chunk: LevelChunk) {
        chunk.findBlocks(this) { pos, state ->
            getStateFor(pos, state)?.let { track(pos, it) }
        }
    }

    override fun getStateFor(pos: BlockPos, state: BlockState): AutoFarmTrackedState? {
        return when {
            Crops.isRipe(world.toAgent(), pos.toAgent(), state.toAgent()) -> AutoFarmTrackedState.ReadyForHarvest

            pos.canUseBoneMeal(state) -> AutoFarmTrackedState.Bonemealable

            state.supportsCocoa -> AutoFarmTrackedState.Plantable.JUNGLE_LOGS

            else -> {
                val cache = BlockPos.MutableBlockPos()
                val stateBelow = cache.setWithOffset(pos, Direction.DOWN).state ?: return null
                if (state.isAir) {
                    // If this position is air, check placeable position below
                    when {
                        stateBelow.supportsCrops ->
                            track(cache, AutoFarmTrackedState.Plantable.FARMLAND)

                        stateBelow.supportsNetherWart ->
                            track(cache, AutoFarmTrackedState.Plantable.SOUL_SAND)
                    }

                    // Air itself should be untracked
                    return null
                } else if (stateBelow.supportsCrops || stateBelow.supportsNetherWart) {
                    // Not air, and block below is either farm or soul sand, untrack it
                    untrack(cache)
                }

                // Check if air above
                if (cache.setWithOffset(pos, Direction.UP).state?.isAir == true) {
                    when {
                        state.supportsCrops -> AutoFarmTrackedState.Plantable.FARMLAND
                        state.supportsNetherWart -> AutoFarmTrackedState.Plantable.SOUL_SAND
                        else -> null
                    }
                } else {
                    null
                }
            }
        }
    }

    override fun test(state: BlockState): Boolean = state.isAutoFarmCandidate()

}

