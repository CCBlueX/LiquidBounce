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
import net.minecraft.world.level.ClipContext
import net.minecraft.world.phys.HitResult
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

    /**
     * Where to walk to for a camera at [cameraPos]: the top of what it looks down at, water in the way included, or
     * the position itself when the player gets there flying anyway.
     */
    internal fun resolveTarget(cameraPos: Vec3): Vec3 {
        if (player.abilities.flying || ModuleFly.running || player.isFallFlying) {
            return cameraPos
        }

        val level = world
        val hit = level.clip(
            ClipContext(
                cameraPos,
                Vec3(cameraPos.x, level.minY.toDouble(), cameraPos.z),
                ClipContext.Block.COLLIDER,
                ClipContext.Fluid.ANY,
                player,
            ),
        )
        if (hit.type != HitResult.Type.BLOCK) {
            return cameraPos
        }

        // The feet rest on top of what is in the way, or float in the water there
        val feet = hit.blockPos.above()
        return when {
            Terrain.live(level).isStandable(feet.toAgent()) -> Vec3.atBottomCenterOf(feet)
            !level.getFluidState(hit.blockPos).isEmpty -> Vec3.atBottomCenterOf(hit.blockPos)
            else -> cameraPos
        }
    }

}
