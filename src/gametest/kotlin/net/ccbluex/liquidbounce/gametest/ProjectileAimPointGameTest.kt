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
import net.ccbluex.liquidbounce.gametest.harness.enable
import net.ccbluex.liquidbounce.utils.math.toRadians
import net.minecraft.world.phys.Vec3
import kotlin.math.cos
import kotlin.math.sin

class ProjectileAimPointGameTest : SingleplayerGameTest({
    context.restoring(ModuleAutoBow) {
        run("difficulty easy")
        run("gamemode survival $playerName")
        run("tp $playerName 0.5 ${origin.y} 0.5 0 0")
        run("fill 0 ${origin.y} 7 0 ${origin.y + 6} 7 stone")
        enable(ModuleAutoBow)

        val y = origin.y.toDouble()
        input.holdKey { it.keyUse }
        try {
            val missed = listOf(30.0, 45.0).filterNot {
                shootsHusk(Vec3(0.5 + 7.0 * sin(it.toRadians()), y, 0.5 + 7.0 * cos(it.toRadians())))
            }
            check(missed.isEmpty()) { "the arrow missed the husk $missed degrees off the axis" }
            check(shootsHusk(Vec3(0.5, y + 7.0, 7.5), "crossbow")) { "the bolt missed the husk on the pillar" }
        } finally {
            input.releaseKey { it.keyUse }
        }
    }
})
