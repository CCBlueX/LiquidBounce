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
import net.ccbluex.liquidbounce.deeplearn.DeepLearningEngine
import net.ccbluex.liquidbounce.deeplearn.motion.MotionMixture
import net.ccbluex.liquidbounce.deeplearn.motion.PredictedMotion
import net.ccbluex.liquidbounce.features.module.modules.combat.aimbot.ModuleAutoBow
import net.ccbluex.liquidbounce.features.module.modules.combat.aimbot.autobow.AutoBowAiPrediction
import net.ccbluex.liquidbounce.features.module.modules.combat.aimbot.autobow.AutoBowAiPrediction.TargetMotion
import net.ccbluex.liquidbounce.features.module.modules.combat.aimbot.autobow.AutoBowAutoShootFeature
import net.ccbluex.liquidbounce.features.module.modules.combat.aimbot.autobow.AutoBowPrediction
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
        configure(AutoBowAiPrediction, "Enabled" to false)
        enable(ModuleAutoBow)

        val center = Vec3(0.5, origin.y.toDouble(), 0.5)

        input.holdKey { it.keyUse }
        try {
            verifyMotionPrediction(center)
            configure(AutoBowAiPrediction, "Enabled" to true)
            verifyCirclingPlayer(center)
            verifyMixture(center, turn = 0.01f)
            configure(AutoBowPrediction, "Enabled" to false)
            verifyMixture(center, turn = 0.03f)
            verifyAiPrediction(center)
        } finally {
            input.releaseKey { it.keyUse }
        }
    }
})

private fun GameTestScope.verifyMotionPrediction(center: Vec3) {
    val runnerHits = shootsPlayer(
        path = { center + Vec3(-6.0 + 0.22 * it, 0.0, 14.0) },
    )
    check(runnerHits >= 2) { "only $runnerHits of 3 arrows hit the running player" }

    verifyCirclingPlayer(center)

    val hoveringHits = shootsPlayer(
        path = { center + Vec3(0.02 * it, 4.0, 10.0) },
    )
    check(hoveringHits > 0) { "three arrows missed the hovering player" }

    run("attribute $playerName minecraft:movement_speed base set 0.7")
    input.holdKey { it.keyLeft }
    try {
        val strafingHits = shootsPlayer(
            path = { center + Vec3(10.0, 0.0, 20.0) },
        )
        check(strafingHits >= 2) { "only $strafingHits of 3 arrows of a strafing player hit" }
    } finally {
        input.releaseKey { it.keyLeft }
        run("attribute $playerName minecraft:movement_speed base reset")
        run("tp $playerName 0.5 ${origin.y} 0.5 0 0")
    }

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
}

private fun GameTestScope.verifyCirclingPlayer(center: Vec3) {
    val hits = shootsPlayer(
        path = { center + Vec3(0.0, 0.0, 14.0).yRot(0.016f * it) },
    )
    check(hits >= 2) { "only $hits of 3 arrows hit the circling player" }
}

private fun GameTestScope.hitsPredictedPlayer(
    center: Vec3,
    turn: Float = 0.03f,
    age: Int = 0,
    motion: (FloatArray) -> PredictedMotion,
) = shootsPlayer(
    path = { center + Vec3(0.0, 0.0, 10.0).yRot(turn * it) },
) { target ->
    val offset = (target.serverPosition - center).yRot(-turn * age)
    val path = (0..100).flatMap {
        val move = offset.yRot(turn * if (it > 2) it + 1 else it) - offset
        listOf(move.x.toFloat(), 0f, move.z.toFloat())
    }
    AutoBowAiPrediction.targetMotion = TargetMotion(
        target.uuid,
        AutoBowAiPrediction.tick - age,
        motion(path.toFloatArray()),
        center + offset,
    )
}

private fun GameTestScope.verifyMixture(center: Vec3, turn: Float) {
    val waypoints = (2..20 step 2) + (25..60 step 5) + (70..100 step 10)
    val hits = hitsPredictedPlayer(center, turn, age = 2) { path ->
        val modes = listOf(-1f to 0.6f, 1f to 0.4f).flatMap { (way, weight) ->
            waypoints.flatMap { listOf(way * path[it * 3], 0f, way * path[it * 3 + 2], 0.2f, 0.2f, 0.2f, 0f, weight) }
        }
        PredictedMotion(FloatArray(path.size), true, doubleArrayOf(), MotionMixture(2, modes.toFloatArray()))
    }
    check(hits >= 2) { "only $hits of 3 arrows hit where the circling player went since the answer" }
}

private fun GameTestScope.verifyAiPrediction(center: Vec3) {
    fun motionAbove(target: Player, height: (Int) -> Float) = TargetMotion(
        target.uuid,
        AutoBowAiPrediction.tick,
        PredictedMotion((0..100).flatMap { listOf(0f, height(it), 0f) }.toFloatArray(), true, doubleArrayOf()),
        target.serverPosition,
    )

    val hits = hitsPredictedPlayer(center) { PredictedMotion(it, true, doubleArrayOf()) }
    check(hits == 3) { "only $hits of 3 arrows along the predicted path hit the circling player" }

    val strays = shootsPlayer({ center + Vec3(0.0, 0.0, 10.0) }) {
        AutoBowAiPrediction.targetMotion = motionAbove(it) { tick -> if (tick > 2) 3f else 0f }
    }
    check(strays == 0) { "$strays arrows along a path above the standing player hit it" }
    check(client { player.inventory.countItem(Items.ARROW) } == 0) { "AutoBow kept its arrows" }

    var outdated: TargetMotion? = null
    check(shootsPlayer({ center + Vec3(0.0, 0.0, 10.0) }) {
        val motion = outdated ?: motionAbove(it, Int::toFloat)
        outdated = motion
        AutoBowAiPrediction.targetMotion = motion
    } > 0) { "three arrows followed an outdated path" }

    check(shootsPlayer({ center + Vec3(0.02 * it, 4.0, 10.0) }) {
        AutoBowAiPrediction.targetMotion = motionAbove(it, Int::toFloat)
    } > 0) { "three arrows followed the path of a flying player" }

    hitsPredictedPlayer(center) { PredictedMotion(it, false, doubleArrayOf()) }
    check(client { player.ticksUsingItem } > 100) { "AutoBow shot although the prediction said to wait" }
}
