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
package net.ccbluex.liquidbounce.features.command.commands.ingame

import com.mojang.brigadier.CommandDispatcher
import net.ccbluex.agent.pathfinder.terrain.Terrain
import net.ccbluex.agent.v26_3.live
import net.ccbluex.agent.v26_3.toAgent
import net.ccbluex.liquidbounce.features.command.CommandException
import net.ccbluex.liquidbounce.features.command.CommandRegistrar
import net.ccbluex.liquidbounce.features.command.brigadier.ClientCommandSource
import net.ccbluex.liquidbounce.features.command.brigadier.register
import net.ccbluex.liquidbounce.features.module.modules.movement.fly.ModuleFly
import net.ccbluex.liquidbounce.features.module.modules.player.ModuleAutoWalk
import net.ccbluex.liquidbounce.features.module.modules.render.ModuleFreeCam
import net.ccbluex.liquidbounce.utils.client.player
import net.ccbluex.liquidbounce.utils.client.world
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.phys.Vec3

/**
 * Come Command
 *
 * Walks to the player's current FreeCam position with [ModuleAutoWalk].
 */
object CommandCome : CommandRegistrar {

    override fun register(dispatcher: CommandDispatcher<ClientCommandSource>) {
        dispatcher.register("come") {
            requires { it.isIngame }
            exec {
                if (!ModuleFreeCam.running || !ModuleFreeCam.PositionState.available) {
                    throw CommandException(t("notInFreeCam"))
                }

                ModuleAutoWalk.goTo(resolveTarget(ModuleFreeCam.PositionState.pos))
                1
            }
        }
    }

    private fun resolveTarget(cameraPos: Vec3): Vec3 {
        if (player.abilities.flying || ModuleFly.running || player.isFallFlying) {
            return cameraPos
        }

        val start = BlockPos.containing(cameraPos)
        if (!world.hasChunkAt(start.x, start.z)) {
            return cameraPos
        }

        val terrain = Terrain.live(world)
        if (terrain.isStandable(start.toAgent()) || terrain.isStandable(start.above().toAgent())) {
            return cameraPos
        }

        val inOpenAir = world.getFluidState(start).isEmpty &&
            world.getBlockState(start).getCollisionShape(world, start).isEmpty
        if (!inOpenAir) {
            return cameraPos
        }

        return scanGroundBelow(terrain, start) ?: cameraPos
    }

    private fun scanGroundBelow(terrain: Terrain, start: BlockPos): Vec3? {
        val top = start.below()
        val minY = world.minY
        if (top.y < minY) {
            return null
        }

        for (cursor in BlockPos.betweenCornersInDirection(top, top.atY(minY), Direction.DOWN.unitVec3)) {
            if (terrain.isStandable(cursor.toAgent()) || !world.getFluidState(cursor).isEmpty) {
                return Vec3.atBottomCenterOf(cursor)
            }
            if (!world.getBlockState(cursor).getCollisionShape(world, cursor).isEmpty) {
                return null
            }
        }
        return null
    }

}
