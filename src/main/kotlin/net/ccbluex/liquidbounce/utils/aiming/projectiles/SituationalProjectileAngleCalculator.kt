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
import net.ccbluex.liquidbounce.utils.render.trajectory.TrajectoryInfo
import net.minecraft.world.entity.EntityDimensions
import net.minecraft.world.phys.Vec3
import kotlin.math.abs

private const val POLYNOMIAL_FALLBACK_DISTANCE = 1.0
private const val POLYNOMIAL_VERIFY_MAX_TICKS = 100

/**
 * Uses the best available implementation of [ProjectileAngleCalculator]
 */
object SituationalProjectileAngleCalculator : ProjectileAngleCalculator {

    private fun usePolynomial(projectileInfo: TrajectoryInfo, sourcePos: Vec3, basePos: Vec3): Boolean {
        return abs(projectileInfo.drag - 1.0) < 1e-6 || basePos.closerThan(sourcePos, POLYNOMIAL_FALLBACK_DISTANCE)
    }

    override fun calculateAngleFor(
        projectileInfo: TrajectoryInfo,
        sourcePos: Vec3,
        targetPosFunction: PositionExtrapolation,
        targetShape: EntityDimensions
    ): Rotation? {
        val basePos = targetPosFunction.getPositionInTicks(0.0)

        val actualImplementation = if (usePolynomial(projectileInfo, sourcePos, basePos)) {
            PolynomialProjectileAngleCalculator
        } else {
            CydhranianProjectileAngleCalculator
        }

        return actualImplementation.calculateAngleFor(projectileInfo, sourcePos, targetPosFunction, targetShape)
    }

    object VerifyHitResult : ProjectileAngleCalculator {
        override fun calculateAngleFor(
            projectileInfo: TrajectoryInfo,
            sourcePos: Vec3,
            targetPosFunction: PositionExtrapolation,
            targetShape: EntityDimensions
        ): Rotation? {
            val basePos = targetPosFunction.getPositionInTicks(0.0)
            if (!usePolynomial(projectileInfo, sourcePos, basePos)) {
                return CydhranianProjectileAngleCalculator.calculateVerifiedAngleFor(
                    projectileInfo = projectileInfo,
                    sourcePos = sourcePos,
                    targetPosFunction = targetPosFunction,
                    targetShape = targetShape,
                )
            }

            val rotation = PolynomialProjectileAngleCalculator.calculateAngleFor(
                projectileInfo,
                sourcePos,
                targetPosFunction,
                targetShape,
            ) ?: return null

            val spawnPos = sourcePos.add(0.0, PROJECTILE_SPAWN_Y_OFFSET, 0.0)
            val clear = CydhranianProjectileAngleCalculator.verifyCurvedTrajectory(
                trajectoryInfo = projectileInfo,
                spawnPos = spawnPos,
                rotation = rotation,
                targetPosFunction = targetPosFunction,
                targetShape = targetShape,
                maxTicks = POLYNOMIAL_VERIFY_MAX_TICKS,
            )
            return if (clear) rotation else null
        }
    }
}
