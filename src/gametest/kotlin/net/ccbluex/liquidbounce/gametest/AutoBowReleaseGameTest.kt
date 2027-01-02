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

import net.ccbluex.gametest.harness.SingleplayerGameTest
import net.ccbluex.liquidbounce.features.module.modules.combat.aimbot.ModuleAutoBow
import net.ccbluex.liquidbounce.features.module.modules.combat.aimbot.autobow.AutoBowAutoShootFeature
import net.ccbluex.liquidbounce.gametest.harness.configure
import net.ccbluex.liquidbounce.gametest.harness.enable
import net.minecraft.world.phys.Vec3

class AutoBowReleaseGameTest : SingleplayerGameTest({
    context.restoring(ModuleAutoBow) {
        run("difficulty easy")
        run("gamemode survival $playerName")
        run("tp $playerName 0.5 ${origin.y} 0.5 90 0")
        configure(AutoBowAutoShootFeature, "UsePrechargedCrossbow" to true)
        enable(ModuleAutoBow)

        val y = origin.y.toDouble()
        val loaded = "crossbow[charged_projectiles=[{id:arrow}]]"
        check((1..3).any { shootsHusk(Vec3(0.5, y, 15.5), loaded) }) {
            "three bolts missed the husk beside the player's view"
        }

        input.holdKey { it.keyUse }
        try {
            check((1..3).any { shootsHusk(Vec3(0.5, y, 30.5)) }) {
                "three arrows missed the husk standing 30 blocks away"
            }
            check((1..3).any { shootsHusk(Vec3(-2.0, y, 8.5), speed = 0.1) }) {
                "three arrows missed the husk gliding past 8 blocks away"
            }
            check(shootsPlayer({ Vec3(0.5, y + 4.0, 10.5) }) > 0) {
                "three arrows missed the player hovering 10 blocks away"
            }
        } finally {
            input.releaseKey { it.keyUse }
        }
    }
})
