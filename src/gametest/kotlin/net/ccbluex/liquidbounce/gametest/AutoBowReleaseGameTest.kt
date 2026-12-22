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
import net.ccbluex.gametest.harness.action.setBlock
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
        run("difficulty easy")
        run("gamemode survival $playerName")
        run("tp $playerName 0.5 ${origin.y} 0.5 0 0")
        enable(ModuleAutoBow)

        check(shootsHusk(x = 0.5, z = 30.5)) { "three arrows missed the husk standing 30 blocks away" }

        val mover = origin.offset(0, 0, -5)
        check(shootsHusk(x = -1.5, z = 8.5) {
            setBlock(
                mover,
                "repeating_command_block{auto:1b,Command:\"execute as @e[type=husk] at @s run tp @s ~0.1 ~ ~\"}"
            )
        }) { "three arrows missed the husk moving sideways 8 blocks away" }
        setBlock(mover, "air")
    }
})

class AutoBowReleaseServerGameTest : ServerGameTest({
    context.restoring(ModuleAutoBow) {
        run("difficulty easy")
        run("gamemode survival $playerName")
        run("tp $playerName 0.5 ${origin.y} 0.5 0 0")
        enable(ModuleAutoBow)

        countHits()
        awaitClient("the ping in the tab list", 1400) { player.ping > 0 }
        countHits()
    }
})

private fun GameTestScope.countHits() {
    for (speed in listOf(0.0, 0.1, 0.2, 0.28)) {
        val hits = (1..5).count { hitsMovingHusk(speed) }
        client { logger.info("AutoBow hits at $speed blocks per tick: $hits of 5, ping ${player.ping} ms") }
    }
}

private fun GameTestScope.hitsMovingHusk(speed: Double): Boolean {
    run("kill @e[type=husk]")
    awaitClient("the last husk to be gone") { !seesHusk() }
    stock(Items.BOW, 1)
    give("minecraft:arrow")
    run(
        "summon husk ${0.5 - speed * 25} ${origin.y} 8.5 {NoAI:1b,Silent:1b,PersistenceRequired:1b,Health:1f}"
    )
    awaitClient("the husk and the arrow") { it.player?.inventory?.countItem(Items.ARROW) == 1 && seesHusk() }

    input.holdKey { it.keyUse }
    try {
        repeat(60) {
            run("execute as @e[type=husk] at @s run tp @s ~$speed ~ ~")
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

private fun GameTestScope.shootsHusk(x: Double, z: Double, move: () -> Unit = {}): Boolean {
    run("kill @e[type=husk]")
    awaitClient("the last husk to be gone") { !seesHusk() }
    stock(Items.BOW, 1)
    give("minecraft:arrow", 3)
    run("summon husk $x ${origin.y} $z {NoAI:1b,Silent:1b,PersistenceRequired:1b,Health:1f}")
    awaitClient("the husk and the arrows") { it.player?.inventory?.countItem(Items.ARROW) == 3 && seesHusk() }

    move()
    input.holdKey { it.keyUse }
    try {
        repeat(120) {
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
