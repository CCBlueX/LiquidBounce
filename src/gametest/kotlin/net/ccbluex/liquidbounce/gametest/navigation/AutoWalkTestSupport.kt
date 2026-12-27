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
package net.ccbluex.liquidbounce.gametest.navigation

import net.ccbluex.gametest.harness.GameTestScope
import net.ccbluex.liquidbounce.features.module.modules.player.ModuleAutoWalk
import net.ccbluex.liquidbounce.gametest.command
import net.ccbluex.liquidbounce.gametest.fromClient
import net.ccbluex.liquidbounce.gametest.onClient
import net.ccbluex.liquidbounce.gametest.playerPosition
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext
import net.minecraft.client.player.LocalPlayer
import net.minecraft.world.phys.Vec3

internal const val GOTO_ARRIVAL = 1.1

internal fun GameTestScope.checkGotoStarted() =
    check(context.fromClient { ModuleAutoWalk.enabled }) { ".goto did not turn AutoWalk on" }

internal fun GameTestScope.checkAutoWalkArrived(destination: Vec3, arrival: Double = GOTO_ARRIVAL) {
    val position = context.playerPosition()
    check(position.distanceTo(destination) <= arrival) { "AutoWalk turned off at $position, not at $destination" }
}

/** Goes to [goal] with `.goto` until AutoWalk turns off within [arrival] of it; true if [flying] held on the way. */
internal fun goto(
    context: ClientGameTestContext,
    goal: Vec3,
    what: String,
    ticks: Int,
    arrival: Double,
    flying: (LocalPlayer) -> Boolean,
): Boolean {
    context.command("goto ${goal.x} ${goal.y} ${goal.z}")
    check(context.fromClient { ModuleAutoWalk.enabled }) { ".goto did not turn AutoWalk on" }

    var flew = false
    repeat(ticks) {
        val (arrived, now) = context.fromClient { mc -> !ModuleAutoWalk.enabled to flying(checkNotNull(mc.player)) }
        flew = flew || now
        if (arrived) {
            val position = context.playerPosition()
            check(position.distanceTo(goal) <= arrival) { "AutoWalk stopped at $position going $what" }
            return flew
        }
        context.waitTick()
    }

    val position = context.playerPosition()
    context.onClient { ModuleAutoWalk.enabled = false }
    error("Did not get $what to $goal within $ticks ticks, stopped at $position")
}
