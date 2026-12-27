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
import net.ccbluex.gametest.harness.action.awaitServer
import net.ccbluex.gametest.harness.action.summon
import net.ccbluex.liquidbounce.gametest.fromClient
import net.ccbluex.liquidbounce.gametest.health
import net.ccbluex.liquidbounce.gametest.playerPosition
import net.ccbluex.liquidbounce.utils.client.logger
import net.ccbluex.liquidbounce.utils.math.horizontalDistanceTo
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext
import net.minecraft.client.player.LocalPlayer
import net.minecraft.core.BlockPos
import net.minecraft.world.phys.Vec3
import kotlin.math.abs

private const val NEAR_SQR = 1.0E-4

internal fun Vec3.arrivedAt(goal: Vec3, radius: Double) =
    horizontalDistanceTo(goal) <= radius + 0.1 && abs(y - goal.y) < 1.0

internal fun Vec3.near(other: Vec3, toleranceSqr: Double = NEAR_SQR) = distanceToSqr(other) < toleranceSqr

/** Teleports the player to [position], facing [yaw], and waits until it stands there. */
internal fun GameTestScope.moveTo(position: Vec3, yaw: Float = 0f) = travel(BlockPos.containing(position), yaw)

/** Runs [block] and fails if it cost the player health on the server. */
internal inline fun GameTestScope.unhurt(what: String, block: () -> Unit) {
    val before = health()
    block()
    val after = health()
    check(after >= before) { "$what: hurt the player from $before to $after" }
}

internal fun GameTestScope.awaitHuskHurt(timeout: Int) =
    awaitServer("entity @e[type=minecraft:husk,nbt=!{Health:20.0f}]", timeout)

/** Waits up to [ticks] for [condition] and fails with [failure] and where the player stopped. */
internal inline fun await(context: ClientGameTestContext, ticks: Int, failure: String, condition: () -> Boolean) {
    repeat(ticks) {
        if (condition()) {
            return
        }
        context.waitTick()
    }
    error("$failure within $ticks ticks, stopped at ${context.playerPosition()}")
}

internal fun awaitPlayer(
    context: ClientGameTestContext,
    ticks: Int,
    failure: String,
    condition: (LocalPlayer) -> Boolean,
) = await(context, ticks, failure) { context.fromClient { condition(checkNotNull(it.player)) } }

/** Watches a run for [timeout] ticks until [arrived] or a fall below [lowest]; why it failed, or null. */
internal fun runCourse(
    context: ClientGameTestContext,
    title: String,
    tag: String,
    lowest: Int,
    timeout: Int,
    arrived: (Vec3) -> Boolean,
): String? = TurnWatch.watch(context, title) {
    for (tick in 0 until timeout) {
        val position = context.playerPosition()
        if (position.y < lowest) {
            return@watch "fell at $position after $tick ticks"
        }
        if (arrived(position)) {
            logger.info("PARKOUR $tag: done in $tick ticks")
            return@watch null
        }
        context.waitTick()
    }

    "not done within $timeout ticks, stopped at ${context.playerPosition()}"
}

internal fun GameTestScope.summonHusk(pos: BlockPos) =
    summon("minecraft:husk", pos, "{NoAI:1b,PersistenceRequired:1b}")

internal fun GameTestScope.removeHusks() = run("kill @e[type=minecraft:husk]")

internal fun GameTestScope.disableNaturalRegeneration() =
    run("gamerule minecraft:natural_health_regeneration false")
