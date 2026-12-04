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

import net.ccbluex.agent.simulation.PositionExtrapolation
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.math.toDegrees
import net.ccbluex.liquidbounce.utils.math.yaw
import net.ccbluex.liquidbounce.utils.render.trajectory.TrajectoryInfo
import net.minecraft.util.Mth
import net.minecraft.world.entity.EntityDimensions
import net.minecraft.world.phys.Vec3
import kotlin.math.atan
import kotlin.math.sqrt

internal const val PROJECTILE_SPAWN_Y_OFFSET = -0.10000000149011612

/**
 * Solves this problem by approximating the trajectory as a second degree polynomial (no air drag).
 * This approximation is accurate for short flight times (~20 ticks) and zero-drag projectiles.
 */
object PolynomialProjectileAngleCalculator : ProjectileAngleCalculator {
    override fun calculateAngleFor(
        projectileInfo: TrajectoryInfo,
        sourcePos: Vec3,
        targetPosFunction: PositionExtrapolation,
        targetShape: EntityDimensions
    ): Rotation? {
        val spawnPos = sourcePos.add(0.0, PROJECTILE_SPAWN_Y_OFFSET, 0.0)
        val centerOffset = Vec3(0.0, targetShape.height * 0.5, 0.0)
        val velocity = projectileInfo.initialVelocity
        if (velocity <= 1e-6) {
            return null
        }

        // Refine estimated flight time iteratively for moving targets
        var estimatedTicks = targetPosFunction.getPositionInTicks(0.0)
            .add(centerOffset)
            .distanceTo(spawnPos) / velocity

        repeat(2) {
            val predictedTarget = targetPosFunction.getPositionInTicks(estimatedTicks).add(centerOffset)
            estimatedTicks = predictedTarget.distanceTo(spawnPos) / velocity
        }

        val diff = targetPosFunction.getPositionInTicks(estimatedTicks).add(centerOffset).subtract(spawnPos)
        val gravity = projectileInfo.gravity
        if (gravity <= 1e-9) {
            return Rotation.lookingAt(diff, Vec3.ZERO)
        }

        val horizontalDistance = diff.horizontalDistance()
        if (horizontalDistance < 1e-4) {
            return Rotation(0.0f, if (diff.y >= 0.0) -90.0f else 90.0f)
        }

        val velocity2 = velocity * velocity
        val velocity4 = velocity2 * velocity2
        val y = diff.y

        val discriminant =
            velocity4 - gravity * (gravity * horizontalDistance * horizontalDistance + 2.0 * y * velocity2)
        if (discriminant < 0.0) {
            return null
        }

        val pitchRad = atan((velocity2 - sqrt(discriminant)) / (gravity * horizontalDistance))
        return Rotation(
            diff.yaw,
            Mth.wrapDegrees(-pitchRad.toDegrees().toFloat())
        )
    }
}
