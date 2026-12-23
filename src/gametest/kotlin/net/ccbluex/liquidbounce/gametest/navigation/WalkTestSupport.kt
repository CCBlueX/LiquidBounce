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
import net.ccbluex.liquidbounce.gametest.fromClient
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext
import net.minecraft.client.player.LocalPlayer
import net.minecraft.world.phys.Vec3

internal const val WALK_GOAL_RADIUS = 0.8
private const val WALK_STILL = 0.02

internal class WalkStops(last: Vec3) {
    private var previous = last
    var count = 0
        private set

    fun observe(position: Vec3, onGround: Boolean) {
        if (onGround && position.subtract(previous).horizontalDistance() < WALK_STILL) {
            count++
        }
        previous = position
    }
}

internal fun ClientGameTestContext.playerPositionAndGround(): Pair<Vec3, Boolean> = fromClient { mc ->
    val player = checkNotNull(mc.player)
    player.position() to player.onGround()
}

internal fun GameTestScope.walkUnhurt(
    walker: TestWalker,
    goal: Vec3,
    ticks: Int,
    what: String,
    acting: () -> Boolean = { false },
    observe: (LocalPlayer) -> Unit = {},
) = unhurt("Walking $what") {
    walker.walk(context, goal, ticks, "Walking $what", "Did not walk $what", acting = acting, observe = observe)
}

internal inline fun <T> GameTestScope.withWalker(
    name: String,
    radius: Double,
    build: Boolean = false,
    block: (TestWalker) -> T,
): T {
    val walker = client { TestWalker(name, radius, build) }
    try {
        return block(walker)
    } finally {
        walker.stop(context)
    }
}
