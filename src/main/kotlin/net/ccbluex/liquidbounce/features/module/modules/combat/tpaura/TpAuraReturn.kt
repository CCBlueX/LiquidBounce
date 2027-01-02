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
package net.ccbluex.liquidbounce.features.module.modules.combat.tpaura

import net.ccbluex.agent.math.BlockPos
import net.ccbluex.agent.math.Vec3 as AgentVec3
import net.ccbluex.agent.navigation.teleport.Teleport
import net.ccbluex.agent.navigation.teleport.Trip
import net.ccbluex.agent.pathfinder.route.Outcome
import net.ccbluex.agent.pathfinder.teleport.Route
import net.ccbluex.agent.pathfinder.terrain.Terrain
import net.ccbluex.agent.v26_3.live
import net.ccbluex.agent.v26_3.toAgent
import net.ccbluex.liquidbounce.utils.client.player
import net.ccbluex.liquidbounce.utils.client.world
import net.ccbluex.liquidbounce.utils.render.route.RouteView
import net.minecraft.util.Util

internal class TpAuraReturn(
    private val trip: Trip,
    private val view: RouteView,
    private val outbound: List<AgentVec3>,
    private val stepLength: () -> Double,
    private val dispatch: (Route, Teleport.Finish) -> Boolean,
    private val search: (AgentVec3, List<BlockPos>) -> Unit,
) {

    private enum class Leg { NONE, TO_RETREAT, TO_HOME }

    private var leg = Leg.NONE
    private var goal: AgentVec3? = null
    private var isSearching = false
    private var startedAt = 0L

    fun reset() {
        leg = Leg.NONE
        isSearching = false
    }

    fun startFallback(from: AgentVec3, home: AgentVec3): Boolean {
        if (from.distanceTo(home) < 1.0) return false

        val terrain = Terrain.live(world)
        goal = home
        leg = Leg.TO_HOME

        terrain.planReturn(from, home, outbound, stepLength())?.let { route ->
            if (dispatch(route, Teleport.Finish.RESYNC)) {
                startedAt = Util.getMillis()
                goal = route.destination
                isSearching = false
                return true
            }
        }

        val retreat = terrain.retreatPos(from, home)
        if (retreat == null) {
            requestSearch(from, home, Leg.TO_HOME)
        } else {
            requestSearch(from, retreat, Leg.TO_RETREAT)
        }
        return true
    }

    fun enterLibrary() {
        leg = Leg.NONE
        goal = null
        isSearching = false
        startedAt = Util.getMillis()
    }

    fun tick(): Boolean {
        if (isSearching) return poll()
        if (leg == Leg.NONE) return tickLibraryReturn()
        return when {
            trip.run?.state != Teleport.State.ACTIVE -> finishLeg()
            Util.getMillis() - startedAt > 8_000L -> land()
            else -> true
        }
    }

    private fun tickLibraryReturn(): Boolean {
        if (!trip.isAway) {
            view.done()
            return false
        }
        if (Util.getMillis() - startedAt > 8_000L) {
            land()
            return false
        }
        return true
    }

    private fun requestSearch(from: AgentVec3, goal: AgentVec3, leg: Leg) {
        search(from, listOf(BlockPos.containing(goal)))
        this.leg = leg
        isSearching = true
        startedAt = Util.getMillis()
    }

    private fun poll(): Boolean = when (val result = trip.poll()) {
        Outcome.Searching -> if (Util.getMillis() - startedAt > 5_000L) land() else true
        Outcome.AlreadyThere -> finishLeg()
        is Outcome.Found -> {
            val route = Terrain.live(world).repairRoute(result.value, stepLength())
            val finish = if (leg == Leg.TO_HOME) Teleport.Finish.RESYNC else Teleport.Finish.HOLD
            if (dispatch(route, finish)) {
                goal = route.destination
                isSearching = false
                startedAt = Util.getMillis()
                true
            } else {
                land()
            }
        }
        is Outcome.Failed -> land()
    }

    private fun finishLeg(): Boolean {
        val from = goal
        if (leg == Leg.TO_RETREAT && from != null) {
            val home = player.position().toAgent()
            val route = Terrain.live(world).planReturn(from, home, outbound, stepLength())
            if (route != null && dispatch(route, Teleport.Finish.RESYNC)) {
                startedAt = Util.getMillis()
                leg = Leg.TO_HOME
                goal = route.destination
                isSearching = false
                return true
            }
            requestSearch(from, home, Leg.TO_HOME)
            return true
        }

        leg = Leg.NONE
        isSearching = false
        view.done()
        return false
    }

    private fun land(): Boolean {
        leg = Leg.NONE
        isSearching = false
        goal = null
        trip.comeBack()
        startedAt = Util.getMillis()
        return trip.isAway
    }
}
