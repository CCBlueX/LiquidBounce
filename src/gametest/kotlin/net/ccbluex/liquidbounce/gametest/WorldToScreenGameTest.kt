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
import net.ccbluex.liquidbounce.event.EventListener
import net.ccbluex.liquidbounce.event.events.OverlayRenderEvent
import net.ccbluex.liquidbounce.utils.client.mc
import net.ccbluex.liquidbounce.utils.render.WorldToScreen
import org.joml.Vector3f
import kotlin.math.abs

private const val OLD_YAW = 0.0f
private const val NEW_YAW = 20.0f

private class WorldToScreenSample(
    val yaw: Float,
    val x: Float,
    val y: Float,
    val centerX: Float,
    val centerY: Float,
)

class WorldToScreenGameTest : SingleplayerGameTest({
    val samples = ArrayList<WorldToScreenSample>()
    val listener = object : EventListener {}
    listener.on(OverlayRenderEvent::class.java) { _ ->
        val sample = sampleFrame()
        if (sample != null) {
            samples += sample
        }
    }.use {
        client { checkNotNull(it.player).absSnapRotationTo(OLD_YAW, 0.0f) }
        awaitClient("a rendered frame at yaw $OLD_YAW") {
            samples.any { sample -> abs(sample.yaw - OLD_YAW) < 0.001f }
        }

        client {
            samples.clear()
            checkNotNull(it.player).absSnapRotationTo(NEW_YAW, 0.0f)
        }
        awaitClient("a rendered frame at yaw $NEW_YAW") {
            samples.any { sample -> abs(sample.yaw - NEW_YAW) < 0.001f }
        }

        client {
            val rotated = samples.filter { abs(it.yaw - NEW_YAW) < 0.001f }
            check(rotated.isNotEmpty()) { "no frame was sampled at yaw $NEW_YAW" }
            for (sample in rotated) {
                check(abs(sample.x - sample.centerX) < 1.0f && abs(sample.y - sample.centerY) < 1.0f) {
                    "WorldToScreen used a stale camera matrix: (${sample.x}, ${sample.y}) instead of " +
                        "screen center (${sample.centerX}, ${sample.centerY})"
                }
            }
        }
    }
})

private fun sampleFrame(): WorldToScreenSample? {
    val gameRenderer = mc.gameRenderer
    val levelState = gameRenderer.gameRenderState().levelRenderState
    val cameraState = levelState.cameraRenderState
    val entityState = cameraState.entityRenderState
    val playerState = levelState.playerRenderState
    if (entityState.bob != 0.0f || entityState.hurtTime >= 0.0f ||
        playerState.portalEffectIntensity != 0.0f || playerState.nauseaEffectIntensity != 0.0f
    ) {
        return null
    }

    val forward = Vector3f(0.0f, 0.0f, -1.0f).rotate(cameraState.orientation)
    val point = cameraState.pos.add(
        forward.x.toDouble() * 10.0,
        forward.y.toDouble() * 10.0,
        forward.z.toDouble() * 10.0,
    )
    val actual = WorldToScreen.calculateScreenPos(point) ?: return null
    val guiScale = mc.window.guiScale.toFloat()
    val target = gameRenderer.mainRenderTarget()
    return WorldToScreenSample(
        cameraState.yRot,
        actual.x,
        actual.y,
        target.width * 0.5f / guiScale,
        target.height * 0.5f / guiScale,
    )
}
