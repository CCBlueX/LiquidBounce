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

package net.ccbluex.liquidbounce.features.module.modules.combat.aimbot.autobow

import net.ccbluex.agent.simulation.PositionExtrapolation
import net.ccbluex.agent.v26_3.toAgent
import net.ccbluex.agent.v26_3.toMinecraft
import net.ccbluex.liquidbounce.config.types.group.ToggleableValueGroup
import net.ccbluex.liquidbounce.features.module.modules.render.debug.DebugCollection
import net.ccbluex.liquidbounce.features.module.modules.render.debug.DebuggedPoint
import net.ccbluex.liquidbounce.features.module.modules.render.debug.debugGeometry
import net.ccbluex.liquidbounce.render.engine.type.Color4b
import net.ccbluex.liquidbounce.utils.block.isReplacedByPlacing
import net.ccbluex.liquidbounce.utils.entity.PlayerSimulationCache
import net.minecraft.core.BlockPos
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.block.state.BlockState

internal object AutoBowPrediction : ToggleableValueGroup(
    AutoBowAimbotFeature,
    "MotionPrediction",
    true,
) {

    fun canPredict(target: Entity): Boolean = running && target is Player &&
        AutoBowAimbotFeature.archer.canPredict(target.toAgent())

    fun motion(target: Entity, delay: Int): PositionExtrapolation {
        val extrapolation = PlayerSimulationCache.extrapolate(target, delay)
        if (!running || target !is Player) {
            return extrapolation
        }
        val motion = PositionExtrapolation { ticks ->
            AutoBowAimbotFeature.archer.positionInTicks(target.toAgent(), delay + ticks)?.toMinecraft()
                ?: extrapolation.getPositionInTicks(ticks)
        }

        debugGeometry("Path") {
            DebugCollection(
                (0..40).map { DebuggedPoint(motion.getPositionInTicks(it.toDouble()), Color4b.GREEN, 0.05) },
            )
        }

        return motion
    }

    fun onBlockChange(pos: BlockPos, oldState: BlockState, newState: BlockState) {
        if (running && oldState.isReplacedByPlacing && !newState.isReplacedByPlacing) {
            AutoBowAimbotFeature.archer.blockPlaced(pos.toAgent())
        }
        AutoBowAiPrediction.onBlockChange(pos, oldState, newState)
    }
}
