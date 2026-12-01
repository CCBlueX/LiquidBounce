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
package net.ccbluex.liquidbounce.features.module.modules.combat.aimbot.autobow.enshuu

import net.ccbluex.agent.simulation.PositionExtrapolation
import net.ccbluex.agent.simulation.SimulatedArrow
import net.ccbluex.agent.v26_3.toAgent
import net.ccbluex.agent.v26_3.toMinecraft
import net.ccbluex.fastutil.component1
import net.ccbluex.fastutil.component2
import net.ccbluex.liquidbounce.features.module.modules.combat.aimbot.autobow.enshuu.EnshuuInferenceClient.PredictionResult
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.aiming.projectiles.PolynomialProjectileAngleCalculator
import net.ccbluex.liquidbounce.utils.aiming.projectiles.SituationalProjectileAngleCalculator
import net.ccbluex.liquidbounce.utils.math.findFunctionMinimumByBisect
import net.ccbluex.liquidbounce.utils.render.trajectory.TrajectoryInfo
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.world.entity.EntityDimensions
import net.minecraft.world.phys.Vec3
import kotlin.math.abs
import kotlin.math.pow

/**
 * Bridges Enshuu-Neo world-frame trajectory predictions to LiquidBounce's standard ballistic solver
 * (`SituationalProjectileAngleCalculator`) and performs tick-by-tick `SimulatedArrow` obstruction checks.
 */
@Suppress("MagicNumber")
internal object EnshuuBallistics {

    const val MAX_SIMULATED_TICKS = 85

    data class BallisticSolution(
        val rotation: Rotation,
        val deltaTImpactSec: Float,
        val rayDir: Vec3,
        val impactFeetPos: Vec3,
        val impactPoint: Vec3,
        val hittable: Boolean,
    )

    data class UnobstructedEstimate(
        val rotation: Rotation,
        val deltaTImpactSec: Float,
        val rayDir: Vec3,
        val impactFeetPos: Vec3,
    )

    /**
     * Wraps MTR predicted offsets for [mode] anchored smoothly to [liveTargetPos] at the current tick.
     * [leadTicks] shifts the queried future time forward (e.g. `1.0` tick to compensate for
     * `RotationManager.serverRotation` release latency when shooting a bow).
     */
    fun createExtrapolation(
        pred: PredictionResult,
        mode: Int,
        currentTick: Int,
        predTick: Int,
        liveTargetPos: Vec3,
        leadTicks: Double = 0.0,
    ): PositionExtrapolation {
        val elapsedSec = (currentTick - predTick).coerceAtLeast(0) / 20.0
        val baseOff = pred.interpolateModeOffset(mode, elapsedSec)
        return PositionExtrapolation { ticks ->
            val shiftedTicks = ticks + leadTicks
            if (shiftedTicks <= 0.0) {
                liveTargetPos
            } else {
                val futOff = pred.interpolateModeOffset(mode, elapsedSec + shiftedTicks / 20.0)
                Vec3(
                    liveTargetPos.x + (futOff[0] - baseOff[0]),
                    liveTargetPos.y + (futOff[1] - baseOff[1]),
                    liveTargetPos.z + (futOff[2] - baseOff[2]),
                )
            }
        }
    }

    /**
     * Pure-math unobstructed ballistic solver using the exact Cydhranian analytical arrow model.
     * Safe to run off the game thread (zero world/entity access).
     */
    fun estimateUnobstructedBallistics(
        trajectoryInfo: TrajectoryInfo,
        sourcePos: Vec3,
        targetDimensions: EntityDimensions,
        extrapolation: PositionExtrapolation,
    ): UnobstructedEstimate? {
        val basePos = extrapolation.getPositionInTicks(0.0)
        val distance = basePos.subtract(sourcePos).length()
        if (distance < 1e-3) return null

        val v0 = trajectoryInfo.initialVelocity
        val drag = trajectoryInfo.drag
        val gravity = trajectoryInfo.gravity
        val centerOffset = Vec3(0.0, targetDimensions.height * 0.5, 0.0)

        if (distance < 5.0 || abs(drag - 1.0) < 1e-9) {
            val estTicks = (distance / v0).coerceIn(1.0, MAX_SIMULATED_TICKS.toDouble())
            val feetPos = extrapolation.getPositionInTicks(estTicks)
            val aimPoint = feetPos.add(centerOffset)
            val rot = PolynomialProjectileAngleCalculator.calculateAngleFor(
                trajectoryInfo,
                sourcePos,
                extrapolation,
                targetDimensions,
            ) ?: Rotation.lookingAt(aimPoint, sourcePos)
            return UnobstructedEstimate(rot, (estTicks / 20.0).toFloat(), rot.directionVector.normalize(), feetPos)
        }

        val maxTravelTicks = (distance / v0 * 1.75).coerceIn(1.0, MAX_SIMULATED_TICKS.toDouble())
        val (ticks, delta) = findFunctionMinimumByBisect(0.0, maxTravelTicks) { t ->
            val dir = directionByTime(
                v0,
                drag,
                gravity,
                extrapolation.getPositionInTicks(t).add(centerOffset),
                sourcePos,
                t,
            )
            abs(dir.length() - 1.0)
        }
        if (delta > 0.1 || !ticks.isFinite() || ticks <= 0.0) {
            return null
        }

        val clampedTicks = ticks.coerceIn(0.5, MAX_SIMULATED_TICKS.toDouble())
        val feetPos = extrapolation.getPositionInTicks(clampedTicks)
        val aimPoint = feetPos.add(centerOffset)
        val rawDir = directionByTime(v0, drag, gravity, aimPoint, sourcePos, clampedTicks)
        if (!rawDir.x.isFinite() || !rawDir.y.isFinite() || !rawDir.z.isFinite() || rawDir.lengthSqr() < 1e-8) {
            return null
        }

        val rotation = Rotation.fromRotationVec(rawDir)
        return UnobstructedEstimate(
            rotation = rotation,
            deltaTImpactSec = (clampedTicks / 20.0).toFloat(),
            rayDir = rotation.directionVector.normalize(),
            impactFeetPos = feetPos,
        )
    }

    /**
     * Solves shooting rotation via LiquidBounce's standard [SituationalProjectileAngleCalculator]
     * against [extrapolation], then verifies obstacle clearance with tick-by-tick [SimulatedArrow].
     */
    fun solveAndVerify(
        world: ClientLevel,
        sourcePos: Vec3,
        trajectoryInfo: TrajectoryInfo,
        targetDimensions: EntityDimensions,
        extrapolation: PositionExtrapolation,
        allowThroughWallsPreAim: Boolean,
    ): BallisticSolution? {
        val unobstructed = estimateUnobstructedBallistics(
            trajectoryInfo,
            sourcePos,
            targetDimensions,
            extrapolation,
        )

        var rotation = SituationalProjectileAngleCalculator.calculateAngleFor(
            trajectoryInfo,
            sourcePos,
            extrapolation,
            targetDimensions,
        )
        if (rotation == null) {
            if (!allowThroughWallsPreAim || unobstructed == null) {
                return null
            }
            rotation = unobstructed.rotation
        }

        val fallbackFeet = unobstructed?.impactFeetPos ?: extrapolation.getPositionInTicks(10.0)
        val fallbackDt = unobstructed?.deltaTImpactSec ?: 0.5f
        return verifyArrowClearance(
            world = world,
            sourcePos = sourcePos,
            trajectoryInfo = trajectoryInfo,
            targetDimensions = targetDimensions,
            extrapolation = extrapolation,
            rotation = rotation,
            fallbackDt = fallbackDt,
            fallbackFeet = fallbackFeet,
        )
    }

    private fun verifyArrowClearance(
        world: ClientLevel,
        sourcePos: Vec3,
        trajectoryInfo: TrajectoryInfo,
        targetDimensions: EntityDimensions,
        extrapolation: PositionExtrapolation,
        rotation: Rotation,
        fallbackDt: Float,
        fallbackFeet: Vec3,
    ): BallisticSolution {
        val rayDir = rotation.directionVector.normalize()
        val arrow = SimulatedArrow(
            world.toAgent(),
            sourcePos.toAgent(),
            rayDir.scale(trajectoryInfo.initialVelocity).toAgent(),
            collideEntities = false,
        )

        for (tick in 1..MAX_SIMULATED_TICKS) {
            val lastPos = arrow.pos.toMinecraft()
            val blockHit = arrow.tick()
            val nextPos = arrow.pos.toMinecraft()

            val predFeet = extrapolation.getPositionInTicks(tick.toDouble())
            val margin = ((tick - 2) / 20.0).coerceIn(0.0, 0.3) + trajectoryInfo.hitboxRadius
            val predBox = targetDimensions.makeBoundingBox(predFeet).inflate(margin)

            val hitOpt = predBox.clip(lastPos, nextPos)
            if (hitOpt.isPresent) {
                return BallisticSolution(
                    rotation = rotation,
                    deltaTImpactSec = tick / 20.0f,
                    rayDir = rayDir,
                    impactFeetPos = predFeet,
                    impactPoint = hitOpt.get(),
                    hittable = true,
                )
            }

            if (blockHit != null) {
                return BallisticSolution(
                    rotation = rotation,
                    deltaTImpactSec = fallbackDt,
                    rayDir = rayDir,
                    impactFeetPos = fallbackFeet,
                    impactPoint = blockHit.location.toMinecraft(),
                    hittable = false,
                )
            }
        }

        return BallisticSolution(
            rotation = rotation,
            deltaTImpactSec = fallbackDt,
            rayDir = rayDir,
            impactFeetPos = fallbackFeet,
            impactPoint = fallbackFeet.add(0.0, targetDimensions.height * 0.5, 0.0),
            hittable = false,
        )
    }

    private fun directionByTime(
        vA: Double,
        drag: Double,
        gravity: Double,
        enemyPos: Vec3,
        headPos: Vec3,
        time: Double,
    ): Vec3 {
        val safeT = time.coerceAtLeast(1e-3)
        val dragPowT = drag.pow(safeT)
        val denom = vA * (dragPowT - 1.0)
        return Vec3(
            (enemyPos.x - headPos.x) * (drag - 1.0) / denom,
            (enemyPos.y - headPos.y) * (drag - 1.0) / denom
                + gravity * (dragPowT - drag * safeT + safeT - 1.0) / (vA * (drag - 1.0) * (dragPowT - 1.0)),
            (enemyPos.z - headPos.z) * (drag - 1.0) / denom,
        )
    }
}
