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

package net.ccbluex.liquidbounce.gametest

import net.ccbluex.gametest.harness.GameTestScope
import net.ccbluex.gametest.harness.ServerGameTest
import net.ccbluex.gametest.harness.SingleplayerGameTest
import net.ccbluex.gametest.harness.action.give
import net.ccbluex.liquidbounce.features.module.modules.combat.aimbot.ModuleAutoBow
import net.ccbluex.liquidbounce.features.module.modules.combat.aimbot.autobow.AutoBowAutoShootFeature
import net.ccbluex.liquidbounce.gametest.harness.configure
import net.ccbluex.liquidbounce.gametest.harness.enable
import net.ccbluex.liquidbounce.utils.client.logger
import net.ccbluex.liquidbounce.utils.client.mc
import net.ccbluex.liquidbounce.utils.client.player
import net.ccbluex.liquidbounce.utils.client.world
import net.ccbluex.liquidbounce.utils.entity.ping
import net.minecraft.world.entity.EntityTypes
import net.minecraft.world.entity.projectile.arrow.AbstractArrow
import net.minecraft.world.item.Items
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

class AutoBowReleaseGameTest : SingleplayerGameTest(autoBowRelease)

class AutoBowReleaseServerGameTest : ServerGameTest({
    context.restoring(ModuleAutoBow) {
        run("difficulty easy")
        run("gamemode survival $playerName")
        run("tp $playerName 0.5 ${origin.y} 0.5 0 0")
        enable(ModuleAutoBow)

        measure("30 blocks, just joined", 8, 30.0)
        awaitClient("the ping in the tab list", 1400) { player.ping > 0 }
        measure("30 blocks", 15, 30.0)
        measure("8 blocks, gliding at 0.1", 12, 8.0, 0.1)
        configure(AutoBowAutoShootFeature, "Charged" to 20)
        measure("30 blocks, Charged 20", 12, 30.0)
    }
})

private fun GameTestScope.measure(name: String, count: Int, distance: Double, speed: Double = 0.0) {
    val shots = List(count) { measuredShot(distance, speed) }
    val hits = shots.count { it.startsWith("hit") }
    client { logger.info("AutoBow $name: $hits of $count, ping ${player.ping} ms: ${shots.joinToString()}") }
}

private fun GameTestScope.measuredShot(distance: Double, speed: Double): String {
    var clientCharge = 0
    var serverCharge = 0.0
    var fps = 0
    val hit = shootsHusk(distance, speed, arrows = 1) {
        fps = mc.fps
        if (player.isUsingItem) {
            clientCharge = player.ticksUsingItem
        }
        val arrow = world.entitiesForRendering().filterIsInstance<AbstractArrow>().firstOrNull { it.tickCount < 4 }
        if (arrow != null && serverCharge == 0.0) {
            val power = arrow.deltaMovement.length() / 0.99.pow(arrow.tickCount) / 3.0
            serverCharge = (200.0 * (sqrt(1.0 + 3.0 * power) - 1.0)).roundToInt() / 10.0
        }
    }
    return "${if (hit) "hit" else "miss"} $clientCharge/$serverCharge at $fps fps"
}

private val autoBowRelease: GameTestScope.() -> Unit = {
    context.restoring(ModuleAutoBow) {
        run("difficulty easy")
        run("gamemode survival $playerName")
        run("tp $playerName 0.5 ${origin.y} 0.5 0 0")
        enable(ModuleAutoBow)

        check(shootsHusk(distance = 30.0)) { "three arrows missed the husk standing 30 blocks away" }
        check(shootsHusk(distance = 8.0, speed = 0.1)) { "three arrows missed the husk gliding 8 blocks away" }
    }
}

private fun GameTestScope.shootsHusk(
    distance: Double,
    speed: Double = 0.0,
    arrows: Int = 3,
    watch: () -> Unit = {},
): Boolean {
    run("execute at $playerName run kill @e[type=husk,distance=..64]")
    awaitClient("the last husk to be gone") { !seesHusk() }
    stock(Items.BOW, 1)
    give("minecraft:arrow", arrows)

    val gliding = listOf("movement_speed", "follow_range", "air_drag_modifier", "friction_modifier")
        .joinToString { "{id:$it,base:0}" }
    run(
        "summon husk ${0.5 - speed * 25} ${origin.y} ${0.5 + distance} " +
            "{Silent:1b,PersistenceRequired:1b,Health:1f,Motion:[${speed}d,0d,0d],attributes:[$gliding]}"
    )
    awaitClient("the husk and the arrows") { it.player?.inventory?.countItem(Items.ARROW) == arrows && seesHusk() }

    input.holdKey { it.keyUse }
    try {
        repeat(40 + 27 * arrows) {
            ticks(1)
            val seen = client {
                watch()
                seesHusk()
            }
            if (!seen) {
                return true
            }
        }
        return false
    } finally {
        input.releaseKey { it.keyUse }
    }
}

private fun seesHusk() = world.entitiesForRendering().any { it.type == EntityTypes.HUSK && it.isAlive }
