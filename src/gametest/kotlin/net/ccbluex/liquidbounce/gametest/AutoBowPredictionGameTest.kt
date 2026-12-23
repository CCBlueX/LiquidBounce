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
import net.ccbluex.liquidbounce.deeplearn.DeepLearningEngine
import net.ccbluex.liquidbounce.deeplearn.motion.PredictedMotion
import net.ccbluex.liquidbounce.features.module.modules.combat.aimbot.ModuleAutoBow
import net.ccbluex.liquidbounce.features.module.modules.combat.aimbot.autobow.AutoBowAutoShootFeature
import net.ccbluex.liquidbounce.features.module.modules.combat.aimbot.autobow.AutoBowPrediction
import net.ccbluex.liquidbounce.features.module.modules.combat.aimbot.autobow.AutoBowPrediction.TargetMotion
import net.ccbluex.liquidbounce.gametest.harness.configure
import net.ccbluex.liquidbounce.gametest.harness.enable
import net.ccbluex.liquidbounce.utils.client.player
import net.ccbluex.liquidbounce.utils.entity.serverPosition
import net.ccbluex.liquidbounce.utils.math.minus
import net.ccbluex.liquidbounce.utils.math.plus
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.Items
import net.minecraft.world.phys.Vec3

class AutoBowPredictionGameTest : SingleplayerGameTest({
    context.restoring(ModuleAutoBow) {
        client { DeepLearningEngine.markUnavailable() }
        run("difficulty easy")
        run("gamemode survival $playerName")
        run("tp $playerName 0.5 ${origin.y} 0.5 0 0")
        configure(AutoBowAutoShootFeature, "Charged" to 20)
        configure(AutoBowPrediction, "Enabled" to true)
        enable(ModuleAutoBow)

        val center = Vec3(0.5, origin.y.toDouble(), 0.5)
        fun hitsCirclingPlayer(shouldShoot: Boolean = true) = shootsPlayer(
            path = { center + Vec3(0.0, 0.0, 10.0).yRot(0.03f * it) },
        ) { target ->
            val offset = target.serverPosition - center
            val path = (0..100).flatMap {
                val move = offset.yRot(0.03f * if (it > 2) it + 1 else it) - offset
                listOf(move.x.toFloat(), 0f, move.z.toFloat())
            }
            AutoBowPrediction.targetMotion = TargetMotion(
                target.uuid,
                AutoBowPrediction.tick,
                PredictedMotion(path.toFloatArray(), shouldShoot, doubleArrayOf()),
            )
        }

        fun motionAbove(target: Player, height: (Int) -> Float) = TargetMotion(
            target.uuid,
            AutoBowPrediction.tick,
            PredictedMotion((0..100).flatMap { listOf(0f, height(it), 0f) }.toFloatArray(), true, doubleArrayOf()),
        )

        input.holdKey { it.keyUse }
        try {
            val hits = hitsCirclingPlayer()
            check(hits == 3) { "only $hits of 3 arrows along the predicted path hit the circling player" }

            val strays = shootsPlayer({ center + Vec3(0.0, 0.0, 10.0) }) {
                AutoBowPrediction.targetMotion = motionAbove(it) { tick -> if (tick > 2) 3f else 0f }
            }
            check(strays == 0) { "$strays arrows along a path above the standing player hit it" }
            check(client { player.inventory.countItem(Items.ARROW) } == 0) { "AutoBow kept its arrows" }

            var outdated: TargetMotion? = null
            check(shootsPlayer({ center + Vec3(0.0, 0.0, 10.0) }) {
                val motion = outdated ?: motionAbove(it, Int::toFloat)
                outdated = motion
                AutoBowPrediction.targetMotion = motion
            } > 0) { "three arrows followed an outdated path" }

            check(shootsPlayer({ center + Vec3(0.02 * it, 4.0, 10.0) }) {
                AutoBowPrediction.targetMotion = motionAbove(it, Int::toFloat)
            } > 0) { "three arrows followed the path of a flying player" }

            hitsCirclingPlayer(shouldShoot = false)
            check(client { player.ticksUsingItem } > 100) { "AutoBow shot although the prediction said to wait" }
        } finally {
            input.releaseKey { it.keyUse }
        }
    }
})
