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

import net.ccbluex.liquidbounce.utils.render.trajectory.TrajectoryInfo
import net.minecraft.core.Direction.Axis
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3

internal data class AutoMaceFlightPlan(val pearl: Vec3, val tick: Int, val destination: Vec3) {

    data class Intercept(val direction: Vec3, val age: Int, val error: Double)

    data class JumpShot(
        val jumpAt: Int,
        val fireAt: Int,
        val origin: Vec3,
        val motion: Vec3,
        val shot: Intercept,
    )

    data class Boost(val delay: Int, val plan: AutoMaceFlightPlan)

    data class Landing(val age: Int, val eye: Vec3)

    data class TargetStep(val box: AABB, val motion: Vec3)

    internal data class PearlImpact(val age: Int, val point: Vec3)

    internal data class Candidate(val plan: AutoMaceFlightPlan, val cost: Double)
}

internal const val MIN_HEIGHT: Double = 0.8
internal val DRAG = TrajectoryInfo.GENERIC.drag.toFloat().toDouble()
internal val TERMINAL: Double = TrajectoryInfo.GENERIC.gravity * DRAG / (1 - DRAG)
internal const val HALF: Double = 0.3125 / 2 + 0.3f
internal const val CENTER_Y: Double = 0.3125 / 2 - 0.15f
internal const val SPREAD: Double = 1.5 * 0.0172275
internal val PEARL_SPREAD_SAMPLES: Array<Vec3> =
    arrayOf(
        Vec3.ZERO,
        Vec3(SPREAD, 0.0, 0.0),
        Vec3(-SPREAD, 0.0, 0.0),
        Vec3(0.0, SPREAD, 0.0),
        Vec3(0.0, -SPREAD, 0.0),
        Vec3(0.0, 0.0, SPREAD),
        Vec3(0.0, 0.0, -SPREAD),
        Vec3(SPREAD, SPREAD, SPREAD),
        Vec3(SPREAD, SPREAD, -SPREAD),
        Vec3(SPREAD, -SPREAD, SPREAD),
        Vec3(SPREAD, -SPREAD, -SPREAD),
        Vec3(-SPREAD, SPREAD, SPREAD),
        Vec3(-SPREAD, SPREAD, -SPREAD),
        Vec3(-SPREAD, -SPREAD, SPREAD),
        Vec3(-SPREAD, -SPREAD, -SPREAD),
    )
internal val AXES: Array<Axis> = Axis.values()
