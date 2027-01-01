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
import net.ccbluex.gametest.harness.action.fill
import net.ccbluex.liquidbounce.features.module.modules.render.ModuleNoFov
import net.ccbluex.liquidbounce.gametest.harness.enable
import net.ccbluex.liquidbounce.gametest.harness.setting
import net.minecraft.client.CameraType

class NoFovGameTest : SingleplayerGameTest({
    context.restoring(ModuleNoFov) {
        fill(origin.offset(1, 0, -5), origin.offset(1, 3, 5), "minecraft:stone")
        run("tp $playerName ${origin.x + 0.7} ${origin.y} ${origin.z + 0.5} 0 0")
        client { ModuleNoFov.ConstantFov.setting<Int>("FOV").set(170) }
        enable(ModuleNoFov)
        ticks(10)
        check(client { it.gameRenderer.gameRenderState().levelRenderState.playerRenderState.blockOverlay == null }) {
            "the wall beside the player covers the screen"
        }

        client { it.options.cameraType = CameraType.THIRD_PERSON_BACK }
        try {
            ticks(10)
            val distance = client {
                it.gameRenderer.mainCamera().position().distanceTo(checkNotNull(it.player).eyePosition)
            }
            check(distance > 3.5) { "the camera is only $distance blocks behind the player" }
        } finally {
            client { it.options.cameraType = CameraType.FIRST_PERSON }
        }
    }
})
