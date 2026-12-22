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
import net.ccbluex.gametest.harness.SingleplayerGameTest
import net.ccbluex.gametest.harness.action.give
import net.ccbluex.liquidbounce.features.module.modules.combat.aimbot.ModuleAutoBow
import net.ccbluex.liquidbounce.gametest.harness.enable
import net.ccbluex.liquidbounce.utils.client.world
import net.ccbluex.liquidbounce.utils.math.toRadians
import net.minecraft.world.entity.EntityTypes
import net.minecraft.world.item.Items
import kotlin.math.cos
import kotlin.math.sin

class ProjectileAimPointGameTest : SingleplayerGameTest({
    context.restoring(ModuleAutoBow) {
        run("difficulty easy")
        run("gamemode survival $playerName")
        run("tp $playerName 0.5 ${origin.y} 0.5 0 0")
        enable(ModuleAutoBow)

        val missed = listOf(30.0, 45.0).filterNot { shootsHusk(it.toRadians()) }
        check(missed.isEmpty()) { "the arrow missed the husk $missed degrees off the axis" }
    }
})

private fun GameTestScope.shootsHusk(angle: Double): Boolean {
    run("kill @e[type=husk]")
    awaitClient("the last husk to be gone") { !seesHusk() }
    stock(Items.BOW, 1)
    give("minecraft:arrow")
    run(
        "summon husk ${0.5 + 7.0 * sin(angle)} ${origin.y} ${0.5 + 7.0 * cos(angle)} " +
            "{NoAI:1b,Silent:1b,PersistenceRequired:1b,Health:1f}"
    )
    awaitClient("the husk and the arrow") { it.player?.inventory?.countItem(Items.ARROW) == 1 && seesHusk() }

    input.holdKey { it.keyUse }
    try {
        repeat(100) {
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
