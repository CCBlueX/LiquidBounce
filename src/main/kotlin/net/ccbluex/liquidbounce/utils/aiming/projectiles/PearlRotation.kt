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

package net.ccbluex.liquidbounce.utils.aiming.projectiles

import net.ccbluex.fastutil.component1
import net.ccbluex.fastutil.component2
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.math.findFunctionMinimumByBisect
import net.ccbluex.liquidbounce.utils.math.toDegrees
import net.ccbluex.liquidbounce.utils.math.toRadians
import net.ccbluex.liquidbounce.utils.math.yaw
import net.ccbluex.liquidbounce.utils.render.trajectory.TrajectoryInfo
import net.ccbluex.liquidbounce.utils.render.trajectory.TrajectoryInfoRenderer
import net.ccbluex.liquidbounce.utils.render.trajectory.TrajectoryInfoRenderer.SimulationResult
import net.ccbluex.liquidbounce.utils.render.trajectory.TrajectoryType
import net.minecraft.SharedConstants
import net.minecraft.core.Direction
import net.minecraft.world.entity.Entity
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.HitResult
import kotlin.math.asin
import kotlin.math.cos

fun pearlRotation(thrower: Entity, target: HitResult, maxMiss: Double): Rotation? {
    fun trajectory(rotation: Rotation) = TrajectoryInfoRenderer.getHypotheticalTrajectory(
        simulationOwner = thrower,
        trajectoryInfo = TrajectoryInfo.GENERIC,
        trajectoryType = TrajectoryType.ENDER_PEARL,
        rotation = rotation,
    )

    val straightYaw = target.location.subtract(thrower.eyePosition).yaw
    val drift = trajectory(Rotation(straightYaw, 0f)).initialVelocity.yRot(straightYaw.toRadians()).x /
        TrajectoryInfo.GENERIC.initialVelocity

    fun rotationAt(pitch: Double): Rotation {
        val turn = asin((drift / cos(pitch.toRadians())).coerceIn(-1.0, 1.0))
        return Rotation(straightYaw + turn.toDegrees().toFloat(), pitch.toFloat())
    }

    fun flightAt(pitch: Double) = trajectory(rotationAt(pitch)).runSimulation(maxTicks = 60)

    fun missOf(flight: SimulationResult): Double {
        val landing = flight.hitResult ?: return Double.MAX_VALUE
        val miss = landing.location.distanceTo(target.location)
        return if (target.isOnTop && !landing.isOnTop) miss + maxMiss else miss
    }

    val pitchStep = 3
    val nearest = (-87..87 step pitchStep).map(Int::toDouble).minBy { pitch ->
        val flight = flightAt(pitch)
        missOf(flight) + flight.positions.size / SharedConstants.TICKS_PER_SECOND.toDouble()
    }
    val (pitch, miss) = findFunctionMinimumByBisect(nearest - pitchStep, nearest + pitchStep, minDelta = 0.2) {
        missOf(flightAt(it))
    }

    return rotationAt(pitch).takeIf { miss <= maxMiss }
}

private val HitResult.isOnTop
    get() = this !is BlockHitResult || direction == Direction.UP
