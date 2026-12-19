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
import net.ccbluex.liquidbounce.utils.math.yaw
import net.ccbluex.liquidbounce.utils.render.trajectory.TrajectoryInfo
import net.ccbluex.liquidbounce.utils.render.trajectory.TrajectoryInfoRenderer
import net.ccbluex.liquidbounce.utils.render.trajectory.TrajectoryType
import net.minecraft.world.entity.EntityDimensions
import net.minecraft.world.phys.Vec3

private const val REFINE_STEPS = 10
private const val REFINE_STEP = 0.1f
private const val LANDING_TOLERANCE = 1.0

data class SimulatedLanding(val rotation: Rotation, val error: Double, val ticks: Int)

object SimulatedProjectileAngleCalculator : ProjectileAngleCalculator {
    const val DEFAULT_MAX_TICKS = 240

    override fun calculateAngleFor(
        projectileInfo: TrajectoryInfo,
        sourcePos: Vec3,
        targetPosFunction: PositionExtrapolation,
        targetShape: EntityDimensions,
    ): Rotation? = calculateLandingForStaticTarget(
        projectileInfo = projectileInfo,
        target = targetPosFunction.getPositionInTicks(0.0),
    )?.rotation

    fun calculateLandingForStaticTarget(
        projectileInfo: TrajectoryInfo,
        target: Vec3,
        trajectoryType: TrajectoryType = projectileInfo.trajectoryType(),
        maxTicks: Int = DEFAULT_MAX_TICKS,
    ): SimulatedLanding? {
        fun simulate(rotation: Rotation): SimulatedLanding? {
            if (!rotation.yaw.isFinite() || !rotation.pitch.isFinite()) {
                return null
            }

            val result = TrajectoryInfoRenderer.getHypotheticalTrajectory(
                simulationOwner = player,
                trajectoryInfo = projectileInfo,
                trajectoryType = trajectoryType,
                rotation = rotation,
            ).runSimulation(maxTicks)
            val landing = result.hitResult?.location ?: return null
            return SimulatedLanding(rotation, landing.distanceTo(target), result.positions.size)
        }

        val analytical = SituationalProjectileAngleCalculator.calculateAngleForStaticTarget(
            projectileInfo,
            target,
            EntityDimensions.fixed(1.0F, 0.0F),
        )?.let(::simulate)
        if (analytical != null && analytical.error <= LANDING_TOLERANCE) {
            return analytical
        }

        val yaw = target.subtract(player.eyePosition).yaw
        val coarse = (-90..90).map { pitch -> simulate(Rotation(yaw, pitch.toFloat())) }
        val arcs = coarse.withIndex().mapNotNull { (index, current) ->
            if (current == null || !isLocalMinimum(coarse, index, current)) {
                return@mapNotNull null
            }

            (-REFINE_STEPS..REFINE_STEPS)
                .mapNotNull { step ->
                    val pitch = (current.rotation.pitch + step * REFINE_STEP).coerceIn(-90f, 90f)
                    simulate(Rotation(yaw, pitch))
                }
                .minByOrNull { it.error }
        }

        return arcs.filter { it.error <= LANDING_TOLERANCE }.minByOrNull { it.ticks }
            ?: arcs.minByOrNull { it.error }
    }

    private fun isLocalMinimum(
        coarse: List<SimulatedLanding?>,
        index: Int,
        current: SimulatedLanding,
    ): Boolean {
        val previous = coarse.getOrNull(index - 1)
        val next = coarse.getOrNull(index + 1)
        return (previous == null || previous.error >= current.error) &&
            (next == null || next.error >= current.error)
    }
}
