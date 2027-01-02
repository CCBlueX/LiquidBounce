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
import net.ccbluex.liquidbounce.features.module.modules.combat.aimbot.autobow.AutoBowPrediction
import net.ccbluex.liquidbounce.gametest.harness.configure
import net.ccbluex.liquidbounce.gametest.harness.enable
import net.ccbluex.liquidbounce.utils.client.player
import net.ccbluex.liquidbounce.utils.math.plus
import net.minecraft.world.item.Items
import net.minecraft.world.phys.Vec3

class AutoBowPredictionGameTest : SingleplayerGameTest({
    context.restoring(ModuleAutoBow) {
        run("difficulty easy")
        run("gamemode survival $playerName")
        run("tp $playerName 0.5 ${origin.y} 0.5 0 0")
        configure(AutoBowAutoShootFeature, "Charged" to 20)
        configure(AutoBowPrediction, "Enabled" to true)
        enable(ModuleAutoBow)

        val center = Vec3(0.5, origin.y.toDouble(), 0.5)

        input.holdKey { it.keyUse }
        try {
            val runnerHits = shootsPlayer(
                path = { center + Vec3(-6.0 + 0.22 * it, 0.0, 14.0) },
            )
            check(runnerHits >= 2) { "only $runnerHits of 3 arrows hit the running player" }

            val circlingHits = shootsPlayer(
                path = { center + Vec3(0.0, 0.0, 14.0).yRot(0.016f * it) },
            )
            check(circlingHits >= 2) { "only $circlingHits of 3 arrows hit the circling player" }

            val hoveringHits = shootsPlayer(
                path = { center + Vec3(0.02 * it, 4.0, 10.0) },
            )
            check(hoveringHits > 0) { "three arrows missed the hovering player" }

            run("fill -2 ${origin.y} 5 2 ${origin.y + 4} 5 stone")
            try {
                val blockedHits = shootsPlayer(
                    path = { center + Vec3(0.0, 0.0, 10.0) },
                )
                check(blockedHits == 0) { "$blockedHits arrows hit through a solid wall" }
                check(client { player.inventory.countItem(Items.ARROW) } == 3) {
                    "AutoBow fired into a solid wall"
                }
            } finally {
                run("fill -2 ${origin.y} 5 2 ${origin.y + 4} 5 air")
            }
        } finally {
            input.releaseKey { it.keyUse }
        }
    }
})
