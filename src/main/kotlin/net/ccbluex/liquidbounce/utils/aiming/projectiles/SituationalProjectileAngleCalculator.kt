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
import net.ccbluex.liquidbounce.utils.client.player
import net.ccbluex.liquidbounce.utils.math.minus
import net.ccbluex.liquidbounce.utils.math.plus
import net.ccbluex.liquidbounce.utils.render.trajectory.TrajectoryInfo
import net.ccbluex.liquidbounce.utils.render.trajectory.TrajectoryInfoRenderer
import net.ccbluex.liquidbounce.utils.render.trajectory.TrajectoryType
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EntityDimensions
import net.minecraft.world.phys.EntityHitResult
import net.minecraft.world.phys.Vec3

/**
 * Uses the best available implementation of [ProjectileAngleCalculator]
 */
object SituationalProjectileAngleCalculator: ProjectileAngleCalculator {
    override fun calculateAngleFor(
        projectileInfo: TrajectoryInfo,
        sourcePos: Vec3,
        targetPosFunction: PositionExtrapolation,
        targetShape: EntityDimensions
    ): Rotation? {
        val basePos = targetPosFunction.getPositionInTicks(0.0)

        val actualImplementation = when {
            projectileInfo.gravity == 0.0 && projectileInfo.drag == 1.0 -> LinearProjectileAngleCalculator
            // Our flagship implementation is unstable at low distances...
            basePos.closerThan(sourcePos, 5.0) -> PolynomialProjectileAngleCalculator
            else -> CydhranianProjectileAngleCalculator
        }

        return actualImplementation.calculateAngleFor(projectileInfo, sourcePos, targetPosFunction, targetShape)
    }

    class VerifyHitResult(private val target: Entity) : ProjectileAngleCalculator {
        private fun resolveTrajectoryType(projectileInfo: TrajectoryInfo): TrajectoryType {
            return when {
                projectileInfo == TrajectoryInfo.POTION -> TrajectoryType.POTION
                projectileInfo == TrajectoryInfo.EXP_BOTTLE -> TrajectoryType.EXP_BOTTLE
                projectileInfo == TrajectoryInfo.FISHING_ROD -> TrajectoryType.FISHING_BOBBER
                projectileInfo == TrajectoryInfo.TRIDENT -> TrajectoryType.TRIDENT
                projectileInfo == TrajectoryInfo.FIREWORK_ROCKET -> TrajectoryType.FIREWORK_ROCKET
                projectileInfo == TrajectoryInfo.GENERIC -> TrajectoryType.SNOWBALL
                projectileInfo.hitboxRadius == TrajectoryInfo.BOW_FULL_PULL.hitboxRadius
                    && projectileInfo.gravity == TrajectoryInfo.BOW_FULL_PULL.gravity
                    && projectileInfo.drag == TrajectoryInfo.BOW_FULL_PULL.drag
                    && projectileInfo.dragInWater == TrajectoryInfo.BOW_FULL_PULL.dragInWater
                    && projectileInfo.copiesPlayerVelocity == TrajectoryInfo.BOW_FULL_PULL.copiesPlayerVelocity -> {
                    TrajectoryType.ARROW
                }

                projectileInfo.gravity == 0.0 && projectileInfo.hitboxRadius >= 1.0 -> {
                    if (projectileInfo.copiesPlayerVelocity) {
                        TrajectoryType.FIREBALL
                    } else {
                        TrajectoryType.WIND_CHARGE
                    }
                }

                else -> TrajectoryType.ARROW
            }
        }

        override fun calculateAngleFor(
            projectileInfo: TrajectoryInfo,
            sourcePos: Vec3,
            targetPosFunction: PositionExtrapolation,
            targetShape: EntityDimensions
        ): Rotation? {
            val rotation = SituationalProjectileAngleCalculator
                .calculateAngleFor(projectileInfo, sourcePos, targetPosFunction, targetShape) ?: return null

            val renderer = TrajectoryInfoRenderer.getHypotheticalTrajectory(
                simulationOwner = player,
                trajectoryInfo = projectileInfo,
                rotation = rotation,
                trajectoryType = resolveTrajectoryType(projectileInfo),
            )

            val result = renderer.runSimulation(300)
            val hit = result.hitResult
            val shift = sourcePos - player.eyePosition
            val path = listOf(sourcePos) + result.positions.map { it + shift }
            val crossesTarget = path.zipWithNext().withIndex().any { (tick, step) ->
                targetShape.makeBoundingBox(targetPosFunction.getPositionInTicks(tick + 1.0))
                    .clip(step.first, step.second).isPresent
            }

            return if (crossesTarget || hit is EntityHitResult && hit.entity === target) {
                rotation
            } else {
                null
            }
        }

    }
}
