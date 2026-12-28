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
package net.ccbluex.liquidbounce.features.module.modules.combat.automace

import net.ccbluex.liquidbounce.deeplearn.models.BundledDenseModel
import net.minecraft.world.phys.Vec3
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

/** Evaluates the bundled 26.3 flight models. The caller still checks world collisions. */
internal object AutoMaceFlightModels {
    const val GLIDE_PITCH = -45f
    const val GLIDE_TICKS = 4

    private val intercept = BundledDenseModel("automace/intercept", 8, 1)
    private val glide = BundledDenseModel("automace/glide", 3, 6)
    private val lunge = BundledDenseModel("automace/lunge", 9, 9)

    /** Returns learned hit probability with a geometric fallback outside the training range. */
    fun interceptionChance(start: Vec3, step: Vec3, half: Double, spread: Double, prior: Double): Double {
        // The hitbox is cubic. Reflect negative motion and order the axes by segment length.
        val input = FloatArray(8)
        input[0] = reflected(start.x, step.x, half)
        input[1] = reflected(start.y, step.y, half)
        input[2] = reflected(start.z, step.z, half)
        input[3] = abs(step.x / half).toFloat()
        input[4] = abs(step.y / half).toFloat()
        input[5] = abs(step.z / half).toFloat()
        swapAxesIfNeeded(input, 0, 1)
        swapAxesIfNeeded(input, 1, 2)
        swapAxesIfNeeded(input, 0, 1)
        input[6] = (spread / half).toFloat()
        input[7] = prior.coerceIn(0.0, 1.0).toFloat()
        if (input.any { !it.isFinite() } || input[3] > 5.5f || input[6] !in 0.05f..2.8f) return prior
        val logit = intercept.predict(input)?.single() ?: return prior
        return 1.0 / (1.0 + exp(-logit.toDouble()))
    }

    data class GlideForecast(val displacement: Vec3, val velocity: Vec3)

    /** Four unobstructed ticks at [GLIDE_PITCH] with normal gravity. */
    fun glideForecast(velocity: Vec3, yaw: Float): GlideForecast? {
        val forward = Vec3.directionFromRotation(0f, yaw)
        val right = Vec3(forward.z, 0.0, -forward.x)
        val input = floatArrayOf(velocity.dot(right).toFloat(), velocity.y.toFloat(), velocity.dot(forward).toFloat())
        if (input[0] !in -1.5f..1.5f || input[1] !in -1.35f..0.7f || input[2] !in -0.85f..2.4f) return null
        val correction = glide.predict(input) ?: return null
        val displacement = velocity.scale(GLIDE_TICKS.toDouble()).add(toWorld(correction, 0, right, forward))
        val endVelocity = velocity.add(toWorld(correction, 3, right, forward))
        return GlideForecast(displacement, endVelocity)
    }

    /** Four ticks of Lunge in air above a clear floor, with the model's correction to the geometric path. */
    fun lungeDisplacement(velocity: Vec3, yaw: Float, pitch: Float, level: Int, height: Double): Vec3? {
        if (height < 0.35 || level !in 1..3 || pitch !in -28f..79f || velocity.y !in -0.55..0.75) return null
        val forward = Vec3.directionFromRotation(0f, yaw)
        val right = Vec3(forward.z, 0.0, -forward.x)
        val sideways = velocity.dot(right)
        val longitudinal = velocity.dot(forward)
        if (sideways !in -0.36..0.36 || longitudinal !in -0.36..0.36) return null
        val angle = Math.toRadians(pitch.toDouble())
        val input = FloatArray(9)
        input[0] = level.toFloat()
        input[1] = sin(angle).toFloat()
        input[2] = cos(angle).toFloat()
        input[3] = sideways.toFloat()
        input[4] = velocity.y.toFloat()
        input[5] = longitudinal.toFloat()
        input[6] = minOf(height, 6.0).toFloat()
        input[7] = 0f
        input[8] = 16f
        val correction = lunge.predict(input) ?: return null

        val travel = 1 + .91 + .91 * .91 + .91 * .91 * .91
        var vy = velocity.y
        var rise = 0.0
        repeat(4) {
            rise += vy
            vy = (vy - .08) * .98
        }
        return right.scale(sideways * travel).add(0.0, rise, 0.0)
            .add(forward.scale((longitudinal + .458 * level * cos(angle)) * travel))
            .add(toWorld(correction, 0, right, forward))
    }

    private fun reflected(position: Double, step: Double, half: Double): Float =
        ((if (step < 0) -position else position) / half).toFloat()

    private fun swapAxesIfNeeded(input: FloatArray, a: Int, b: Int) {
        if (input[a + 3] >= input[b + 3]) return
        val start = input[a]
        val step = input[a + 3]
        input[a] = input[b]
        input[a + 3] = input[b + 3]
        input[b] = start
        input[b + 3] = step
    }

    private fun toWorld(values: FloatArray, offset: Int, right: Vec3, forward: Vec3): Vec3 =
        right.scale(values[offset].toDouble()).add(0.0, values[offset + 1].toDouble(), 0.0)
            .add(forward.scale(values[offset + 2].toDouble()))
}
