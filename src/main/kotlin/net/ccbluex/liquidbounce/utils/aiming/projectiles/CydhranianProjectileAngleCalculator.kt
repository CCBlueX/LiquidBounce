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
import net.ccbluex.fastutil.component1
import net.ccbluex.fastutil.component2
import net.ccbluex.liquidbounce.features.module.modules.combat.aimbot.ModuleProjectileAimbot
import net.ccbluex.liquidbounce.features.module.modules.render.debug.DebuggedLineSegment
import net.ccbluex.liquidbounce.features.module.modules.render.debug.debugGeometry
import net.ccbluex.liquidbounce.render.engine.type.Color4b
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.math.findFunctionMinimumByBisect
import net.ccbluex.liquidbounce.utils.math.withLength
import net.ccbluex.liquidbounce.utils.render.trajectory.TrajectoryInfo
import net.minecraft.world.entity.EntityDimensions
import net.minecraft.world.phys.Vec3
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.ln
import kotlin.math.pow

/**
 * Implements the angle calculator described by Cydhra
 * ([see here](https://gitlab.com/Cydhra/Vibrant/-/blob/master/doc/main.pdf)).
 *
 * This is currently used as the flagship implementation. When the distance between the source and target pos is low,
 * this implementation often malfunctions. Use a backup calculator for low distances instead.
 */
object CydhranianProjectileAngleCalculator: ProjectileAngleCalculator {
    /**
     * @param sourcePos the position the projectile originates from (usually the player's eyePos)
     */
    override fun calculateAngleFor(
        projectileInfo: TrajectoryInfo,
        sourcePos: Vec3,
        targetPosFunction: PositionExtrapolation,
        targetShape: EntityDimensions
    ): Rotation? {
        val flightInfo = if (projectileInfo.trajectoryType().requiresInitialTickCorrection) {
            projectileInfo.copy(initialVelocity = projectileInfo.initialVelocity * projectileInfo.drag)
        } else {
            projectileInfo
        }
        val calculatedLookVec =
            predictArrowDirection(flightInfo, sourcePos, targetShape, targetPosFunction, projectileInfo.drift())

        return calculatedLookVec?.let(Rotation::fromRotationVec)
    }

    private fun getDirectionByTime(
        trajectoryInfo: TrajectoryInfo,
        enemyPosition: Vec3,
        playerHeadPosition: Vec3,
        time: Double,
        drift: Vec3,
    ): Vec3 {
        val vA = trajectoryInfo.initialVelocity
        val resistanceFactor = trajectoryInfo.drag
        val g = trajectoryInfo.gravity
        val driftTime = (resistanceFactor.pow(time) - 1) / (resistanceFactor - 1)

        return Vec3(
            (enemyPosition.x - playerHeadPosition.x - drift.x * driftTime) * (resistanceFactor - 1)
                / (vA * (resistanceFactor.pow(time) - 1)),

            (enemyPosition.y - playerHeadPosition.y - drift.y * driftTime) * (resistanceFactor - 1)
                / (vA * (resistanceFactor.pow(time) - 1)) + g * (resistanceFactor.pow(time)
                - resistanceFactor * time + time - 1)
                / (vA * (resistanceFactor - 1) * (resistanceFactor.pow(time) - 1)),

            (enemyPosition.z - playerHeadPosition.z - drift.z * driftTime) * (resistanceFactor - 1)
                / (vA * (resistanceFactor.pow(time) - 1))
        )
    }

    private fun getVelocityOnImpact(trajectoryInfo: TrajectoryInfo, ticksPassed: Double, initialDir: Vec3): Vec3 {
        val dX = initialDir.x
        val dY = initialDir.y
        val dZ = initialDir.z

        val rProj = trajectoryInfo.drag
        val vProj = trajectoryInfo.initialVelocity
        val g = trajectoryInfo.gravity
        val t = ticksPassed

        val fResistance = rProj - 1

        return Vec3(
            (dX * rProj.pow(t) * ln(rProj) * vProj) / fResistance,
            (dY * fResistance * rProj.pow(t) * ln(rProj) * vProj - g * (rProj.pow(t) * ln(rProj) - rProj + 1))
                / fResistance.pow(2),
            (dZ * rProj.pow(t) * ln(rProj) * vProj) / fResistance
        )
    }

    /**
     * Calculates how long the arrow would fly when hitting the target (see paper)
     */
    private fun calculatePossibleTravelTimeToTarget(
        trajectoryInfo: TrajectoryInfo,
        playerHeadPosition: Vec3,
        positionFunction: PositionExtrapolation,
        defaultBoxOffset: Vec3,
        drift: Vec3,
    ): Double? {
        val line = positionFunction.getPositionInTicks(0.0).subtract(playerHeadPosition)
        val distance = line.length()
        val speed = trajectoryInfo.initialVelocity
        val closingSpeed = (speed + drift.dot(line) / distance).coerceAtLeast(speed / 2)

        // The max travel time which we expect the arrow to fly. The bisect function expects only
        // one minimum (= one solution). In most cases, there are actually two solutions. We don't want the second
        // solution as involves longer flight times than the first solution. This maximum guarantees that the found
        // solution may only take 75% longer than the straight line to the target.
        val maxTravelTime = distance / closingSpeed * 1.75

        // Calculate how long the arrow would need to travel to hit the entity with the given position function.
        val (ticks, delta) = findFunctionMinimumByBisect(0.0, maxTravelTime) { ticks ->
            val newLimit = getDirectionByTime(
                trajectoryInfo,
                enemyPosition = positionFunction.getPositionInTicks(ticks).add(defaultBoxOffset),
                playerHeadPosition = playerHeadPosition,
                time = ticks,
                drift = drift,
            )

            abs(newLimit.length() - 1)
        }

        // If the length returned rotation is not close to 1.0, return (-> see document)
        if (delta > 1E-1) {
            return null
        }

        return ticks
    }

    private fun predictArrowDirection(
        trajectoryInfo: TrajectoryInfo,
        playerHeadPosition: Vec3,
        targetDimensions: EntityDimensions,
        positionFunction: PositionExtrapolation,
        drift: Vec3,
    ): Vec3? {
        val defaultBoxOffset = Vec3(
            targetDimensions.width * 0.5,
            targetDimensions.height * 0.5,
            targetDimensions.width * 0.5
        )

        val ticksUntilImpact = calculatePossibleTravelTimeToTarget(
            trajectoryInfo,
            playerHeadPosition,
            positionFunction,
            defaultBoxOffset,
            drift
        ) ?: return null

        val entityPositionOnImpact = positionFunction.getPositionInTicks(ticksUntilImpact)

        val finalDirection = getDirectionByTime(
            trajectoryInfo,
            enemyPosition = entityPositionOnImpact.add(defaultBoxOffset),
            playerHeadPosition = playerHeadPosition,
            time = ticksUntilImpact,
            drift = drift,
        )

        val directionOnImpact = getVelocityOnImpact(
            trajectoryInfo,
            ticksUntilImpact,
            finalDirection.add(drift.scale(1 / trajectoryInfo.initialVelocity))
        ).normalize()

        ModuleProjectileAimbot.debugGeometry("inboundDirection") {
            DebuggedLineSegment(
                entityPositionOnImpact,
                entityPositionOnImpact.add(directionOnImpact.withLength(2.0)),
                Color4b.BLUE
            )
        }

        val finalTargetPos = ProjectileTargetPointFinder.findHittablePosition(
            playerHeadPosition,
            directionOnImpact,
            entityPositionOnImpact,
            targetEntityBox = targetDimensions.makeBoundingBox(entityPositionOnImpact)
                .inflate(trajectoryInfo.hitboxRadius)
        ) ?: return null

        var hitPos = finalTargetPos
        var hitTicks = ticksUntilImpact
        repeat(2) {
            val ticksToBox = ceil(hitTicks + trajectoryInfo.hitboxRadius / trajectoryInfo.initialVelocity)
            hitPos = positionFunction.getPositionInTicks(ticksToBox)
                .add(finalTargetPos.subtract(entityPositionOnImpact))
            hitTicks = calculatePossibleTravelTimeToTarget(
                trajectoryInfo,
                playerHeadPosition,
                PositionExtrapolation.constant(hitPos),
                Vec3.ZERO,
                drift
            ) ?: return null
        }

        return getDirectionByTime(trajectoryInfo, hitPos, playerHeadPosition, hitTicks, drift)
    }


}
