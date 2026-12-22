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
import net.ccbluex.liquidbounce.features.addon.AddonApi
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.aiming.data.RotationDelta
import net.ccbluex.liquidbounce.utils.aiming.data.Surface
import net.ccbluex.liquidbounce.utils.client.player
import net.ccbluex.liquidbounce.utils.entity.PlayerSimulationCache
import net.ccbluex.liquidbounce.utils.entity.getBoundingBoxAt
import net.ccbluex.liquidbounce.utils.render.trajectory.TrajectoryDescriptor
import net.ccbluex.liquidbounce.utils.render.trajectory.TrajectoryInfoRenderer
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.projectile.ProjectileUtil
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3

@AddonApi
class ProjectileSurface private constructor(
    box: AABB,
    private val projectile: TrajectoryDescriptor,
    private val boxIn: (ticks: Double) -> AABB,
) : Surface(box, throughWalls = true) {

    constructor(box: AABB, projectile: TrajectoryDescriptor) : this(box, projectile, { box })

    @JvmOverloads
    constructor(
        entity: LivingEntity,
        projectile: TrajectoryDescriptor,
        motion: PositionExtrapolation = PlayerSimulationCache.extrapolate(entity),
    ) : this(entity.boundingBox, projectile, { entity.getBoundingBoxAt(motion.getPositionInTicks(it)) })

    override fun sizeAround(rotation: Rotation, eyes: Vec3) = RotationDelta(0f, 0f)

    override fun isHitBy(eyes: Vec3, rotation: Rotation): Boolean {
        val flight = TrajectoryInfoRenderer.getHypotheticalTrajectory(
            player,
            projectile.trajectoryInfo,
            projectile.trajectoryType,
            rotation,
        ).runSimulation(300, hitsEntities = false)

        return (listOf(eyes) + flight.positions).zipWithNext().withIndex().any { (index, step) ->
            val (from, to) = step
            val ticks = index + 1
            val target = boxIn(ticks.toDouble())
            val margin = ((ticks - 2) / 20.0).coerceIn(0.0, ProjectileUtil.DEFAULT_ENTITY_HIT_RESULT_MARGIN.toDouble())
            target.contains(from) || target.clip(from, to).isPresent || target.inflate(margin).clip(from, to).isPresent
        }
    }

}

internal fun TrajectoryDescriptor.aimAt(
    entity: LivingEntity,
    motion: PositionExtrapolation = PlayerSimulationCache.extrapolate(entity),
): Pair<Rotation, Surface>? = SituationalProjectileAngleCalculator
    .calculateAngleFor(trajectoryInfo, player.eyePosition, motion, entity.dimensions)
    ?.let { it to ProjectileSurface(entity, this, motion) }
