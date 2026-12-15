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
import net.ccbluex.liquidbounce.utils.aiming.data.Surface
import net.ccbluex.liquidbounce.utils.aiming.data.SurfaceInspection
import net.ccbluex.liquidbounce.utils.client.player
import net.ccbluex.liquidbounce.utils.entity.PlayerSimulationCache
import net.ccbluex.liquidbounce.utils.math.fma
import net.ccbluex.liquidbounce.utils.render.trajectory.TrajectoryDescriptor
import net.ccbluex.liquidbounce.utils.render.trajectory.TrajectoryInfoRenderer
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.EntityHitResult
import net.minecraft.world.phys.Vec3
import kotlin.math.max

@AddonApi
class ProjectileSurface private constructor(
    box: AABB,
    private val projectile: TrajectoryDescriptor,
    private val entity: Entity?,
    private val motion: PositionExtrapolation?,
) : Surface(box, throughWalls = true) {

    constructor(
        entity: Entity,
        projectile: TrajectoryDescriptor,
        motion: PositionExtrapolation = PlayerSimulationCache.extrapolate(entity),
    ) : this(entity.boundingBox, projectile, entity, motion)

    constructor(box: AABB, projectile: TrajectoryDescriptor) : this(box, projectile, null, null)

    private val start = entity?.position()

    override fun isHitBy(eyes: Vec3, rotation: Rotation): Boolean {
        val flight = TrajectoryInfoRenderer.getHypotheticalTrajectory(
            player,
            projectile.trajectoryInfo,
            projectile.trajectoryType,
            rotation,
        ).runSimulation(300)
        if (entity != null && (flight.hitResult as? EntityHitResult)?.entity === entity) {
            return true
        }

        val target = box.inflate(projectile.trajectoryInfo.hitboxRadius)
        var from = player.eyePosition.subtract(0.0, 0.1f.toDouble(), 0.0)
        return flight.positions.withIndex().any { (tick, to) ->
            val moved = if (motion != null && start != null) {
                target.move(motion.getPositionInTicks(tick + 1.0).subtract(start))
            } else {
                target
            }
            (moved.contains(to) || moved.clip(from, to).isPresent).also { from = to }
        }
    }

    override fun inspect(eyes: Vec3, view: Rotation, goal: Rotation): SurfaceInspection {
        val miss = "projectile misses".takeUnless { isHitBy(eyes, view) }
        val distance = max(eyes.distanceTo(box.center), 1.0)
        val aimed = eyes.fma(distance, goal.viewVector)
        val landing = eyes.fma(eyes.distanceTo(aimed), view.viewVector)
        return SurfaceInspection(describe("projectile target"), miss, landing, aimed)
    }

}

internal fun TrajectoryDescriptor.aimAt(entity: LivingEntity): Pair<Rotation, Surface>? =
    SituationalProjectileAngleCalculator.calculateAngleForEntity(trajectoryInfo, entity)
        ?.let { it to ProjectileSurface(entity, this) }
