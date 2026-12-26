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

import net.ccbluex.gametest.harness.connection.GameTestEnvironment
import net.ccbluex.liquidbounce.gametest.fromClient
import net.ccbluex.liquidbounce.gametest.onClient
import net.ccbluex.liquidbounce.utils.navigation.NavigationBaseValueGroup
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext
import net.minecraft.client.player.LocalPlayer
import net.minecraft.world.phys.Vec3

/** `-PgameTestNavigation=false` skips the navigation game tests, which take minutes. */
private val navigationGameTests = System.getProperty("net.ccbluex.liquidbounce.gametest.navigation") != "false"

/** The navigation game tests, one entrypoint so that they can be skipped together. */
class NavigationGameTests : FabricClientGameTest {

    /**
     * The teleport engine moves the player further per packet than walking could. Every anticheat catches that,
     * Paper's own checks are what it is made for.
     */
    private val paperOnly = listOf(
        TeleportCommandGameTest(),
        TeleportRouteGameTest(),
        TeleportReachGameTest(),
    )

    private val tests = listOf(
        WalkNavigationGameTest(),
        AutoWalkGameTest(),
        AutoWalkStagesGameTest(),
        AutoWalkBridgeGameTest(),
        AutoWalkTravelGameTest(),
        AutoWalkTravelServerGameTest(),
        WalkParkourGameTest(),
        ParkourAssistGameTest(),
        ParkourEdgeGameTest(),
        WalkSneakGameTest(),
        WalkSwimGameTest(),
        WalkBlockedGameTest(),
        PlayerMotionGameTest(),
        FlightNavigationGameTest(),
        FlyLandingGameTest(),
        RideNavigationGameTest(),
        ElytraTravelGameTest(),
    )

    override fun runTest(context: ClientGameTestContext) {
        if (!navigationGameTests) {
            return
        }
        val run = if (GameTestEnvironment.paperOnly) paperOnly + tests else tests
        run.forEach { it.runTest(context) }
    }

}

/** Walks to [goal] while [active]; make it on the client thread. */
internal class TestWalker(name: String, private val radius: Double, build: Boolean = false) :
    NavigationBaseValueGroup<Unit>(
        name = name, enabled = true, allowBreak = build, allowPlace = build, showRoute = false,
    ) {

    @Volatile
    var active = false

    @Volatile
    var goal: Vec3? = null

    override val running: Boolean
        get() = active && super.running

    override fun createNavigationContext() = Unit

    override fun calculateGoalPosition(context: Unit) = goal

    override fun goalRadius(context: Unit) = radius

    fun start(context: ClientGameTestContext) = context.onClient { active = true }

    fun stop(context: ClientGameTestContext) = context.onClient {
        active = false
        goal = null
    }

    fun <T> walking(context: ClientGameTestContext, goal: Vec3, block: () -> T): T {
        context.onClient { this.goal = goal }
        try {
            return block()
        } finally {
            context.onClient { this.goal = null }
        }
    }

    /** Walks to [goal] under [TurnWatch] and fails with [failure] after [ticks]; [observe] sees every tick. */
    fun walk(
        context: ClientGameTestContext,
        goal: Vec3,
        ticks: Int,
        title: String,
        failure: String,
        acting: () -> Boolean = { false },
        observe: (LocalPlayer) -> Unit = {},
    ) = walking(context, goal) {
        TurnWatch.watch(context, title, acting) {
            await(context, ticks, "$failure to $goal") {
                context.fromClient { mc ->
                    val player = checkNotNull(mc.player)
                    observe(player)
                    player.position().arrivedAt(goal, radius)
                }
            }
        }
    }
}
