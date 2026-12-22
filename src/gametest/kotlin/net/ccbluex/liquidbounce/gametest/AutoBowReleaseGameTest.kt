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
import net.ccbluex.liquidbounce.gametest.harness.enable
import net.ccbluex.liquidbounce.utils.client.logger
import net.ccbluex.liquidbounce.utils.client.player
import net.ccbluex.liquidbounce.utils.client.world
import net.ccbluex.liquidbounce.utils.entity.ping
import net.minecraft.world.entity.EntityTypes
import net.minecraft.world.item.Items

class AutoBowReleaseGameTest : SingleplayerGameTest({
    context.restoring(ModuleAutoBow) {
        takeBow()

        check(shootsHusk(distance = 30.0, arrows = 3)) { "three arrows missed the husk standing 30 blocks away" }
        check(shootsHusk(distance = 8.0, arrows = 3, speed = 0.1)) {
            "three arrows missed the husk moving sideways 8 blocks away"
        }
    }
})

class AutoBowReleaseServerGameTest : ServerGameTest({
    context.restoring(ModuleAutoBow) {
        takeBow()
        awaitClient("the ping in the tab list", 1400) { player.ping > 0 }

        for (speed in listOf(0.0, 0.2, 0.28, 0.4, 0.6)) {
            val hits = (1..10).count { shootsHusk(distance = 8.0, arrows = 1, speed) }
            client { logger.info("AutoBow hits at $speed blocks per tick: $hits of 10, ping ${player.ping} ms") }
        }
    }
})

private fun GameTestScope.takeBow() {
    run("difficulty easy")
    run("gamemode survival $playerName")
    run("tp $playerName 0.5 ${origin.y} 0.5 0 0")
    enable(ModuleAutoBow)
}

private fun GameTestScope.shootsHusk(distance: Double, arrows: Int, speed: Double = 0.0): Boolean {
    run("kill @e[type=husk]")
    awaitClient("the last husk to be gone") { !seesHusk() }
    stock(Items.BOW, 1)
    give("minecraft:arrow", arrows)

    val gliding = listOf("movement_speed", "follow_range", "air_drag_modifier", "friction_modifier")
        .joinToString { "{id:$it,base:0}" }
    run(
        "summon husk ${0.5 - speed * 25} ${origin.y} ${0.5 + distance} " +
            "{Silent:1b,PersistenceRequired:1b,Health:1f,Motion:[${speed}d,0d,0d],attributes:[$gliding]}"
    )
    awaitClient("the husk and the arrows") {
        it.player?.inventory?.countItem(Items.ARROW) == arrows && seesHusk()
    }

    input.holdKey { it.keyUse }
    try {
        repeat(40 + 25 * arrows) {
            ticks(1)
            if (!client { seesHusk() }) {
                return true
            }
        }
        return false
    } finally {
        input.releaseKey { it.keyUse }
    }
}

private fun seesHusk() = world.entitiesForRendering().any { it.type == EntityTypes.HUSK && it.isAlive }
