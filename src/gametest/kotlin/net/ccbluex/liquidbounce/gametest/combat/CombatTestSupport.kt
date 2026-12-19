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
package net.ccbluex.liquidbounce.gametest.combat

import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.gametest.restoring
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext
import net.minecraft.util.Mth
import net.minecraft.world.level.levelgen.Heightmap
import kotlin.math.abs

internal fun ClientGameTestContext.combatTest(
    vararg modules: ClientModule,
    checks: (server: TestServerContext, y: Int) -> Unit,
) = restoring(*modules) {
    worldBuilder().create().use { world ->
        val server = world.server
        val y = server.computeOnServer<Int, RuntimeException> {
            it.overworld().getHeight(Heightmap.Types.MOTION_BLOCKING, 0, 0)
        }
        server.runCommand("gamerule spawn_mobs false")
        server.runCommand("fill -8 ${y - 1} -8 8 ${y - 1} 8 stone")
        server.runCommand("fill -8 $y -8 8 ${y + 4} 8 air")
        server.runCommand("gamemode survival @a")
        server.runCommand("clear @a")
        server.runCommand("kill @e[type=!player]")
        face(this, server, y, 0f)

        checks(server, y)
    }
}

internal fun face(
    context: ClientGameTestContext,
    server: TestServerContext,
    y: Int,
    yaw: Float,
    pitch: Float = 0f,
) {
    server.runCommand("tp @a 0.5 $y 0.5 $yaw $pitch")
    context.waitFor({ client ->
        val player = client.player ?: return@waitFor false
        Mth.degreesDifferenceAbs(player.yRot, yaw) < 1f && abs(player.xRot - pitch) < 1f && player.y == y.toDouble()
    }, WAIT_TICKS)
    context.waitTicks(SETTLE_TICKS)
}

internal const val WAIT_TICKS = 100
internal const val SETTLE_TICKS = 5
