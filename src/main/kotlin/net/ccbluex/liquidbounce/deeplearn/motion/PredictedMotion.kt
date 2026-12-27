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

package net.ccbluex.liquidbounce.deeplearn.motion

import net.ccbluex.liquidbounce.utils.math.ceilToInt
import net.minecraft.world.phys.Vec3

internal class PredictedMotion(
    private val path: FloatArray,
    val shouldShoot: Boolean,
    val memory: DoubleArray,
    val mixture: MotionMixture? = null,
) {

    fun offsetAt(ticks: Double): Vec3 {
        val tick = ticks.coerceIn(0.0, path.size / 3 - 1.0)
        return offset(tick.toInt()).lerp(offset(tick.ceilToInt()), tick % 1.0)
    }

    private fun offset(tick: Int) = Vec3(
        path[tick * 3].toDouble(),
        path[tick * 3 + 1].toDouble(),
        path[tick * 3 + 2].toDouble(),
    )
}
