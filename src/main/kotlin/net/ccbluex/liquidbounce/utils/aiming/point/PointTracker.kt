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
package net.ccbluex.liquidbounce.utils.aiming.point

import net.ccbluex.liquidbounce.config.types.group.ValueGroup
import net.ccbluex.liquidbounce.event.EventListener
import net.ccbluex.liquidbounce.features.module.modules.render.debug.DebugCollection
import net.ccbluex.liquidbounce.features.module.modules.render.debug.DebuggedBox
import net.ccbluex.liquidbounce.features.module.modules.render.debug.DebuggedPoint
import net.ccbluex.liquidbounce.features.module.modules.render.debug.debugGeometry
import net.ccbluex.liquidbounce.render.engine.type.Color4b
import net.ccbluex.liquidbounce.utils.aiming.aim.Aim
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.aiming.data.RotationWithVector
import net.ccbluex.liquidbounce.utils.aiming.point.exempts.ExemptBestHitVector
import net.ccbluex.liquidbounce.utils.aiming.point.exempts.ExemptBoxPart
import net.ccbluex.liquidbounce.utils.aiming.point.exempts.ExemptContext
import net.ccbluex.liquidbounce.utils.aiming.point.features.PointProcessorDelay
import net.ccbluex.liquidbounce.utils.aiming.point.features.PointProcessorGaussian
import net.ccbluex.liquidbounce.utils.aiming.point.features.PointProcessorLazy
import net.ccbluex.liquidbounce.utils.aiming.preference.LeastDifferencePreference
import net.ccbluex.liquidbounce.utils.aiming.utils.projectPointsOnBox
import net.ccbluex.liquidbounce.utils.aiming.utils.raytraceBox
import net.ccbluex.liquidbounce.utils.client.player
import net.ccbluex.liquidbounce.utils.entity.PlayerSimulationCache
import net.ccbluex.liquidbounce.utils.entity.getBoundingBoxAt
import net.ccbluex.liquidbounce.utils.math.getNearestPoint
import net.ccbluex.liquidbounce.utils.raytracing.isLookingAtEntity
import net.minecraft.world.entity.Entity
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import kotlin.math.abs

class PointTracker @JvmOverloads constructor(
    val parent: EventListener,
    private val aim: () -> Aim? = { null },
) : ValueGroup("AimPoint"), EventListener {

    override fun parent() = parent

    private val predicateBoxParts by multiEnumChoice<ExemptBoxPart>("ExemptBoxParts")
    private val predicateBestHitVector = tree(ExemptBestHitVector(this))

    /**
     * This introduces a layer of randomness to the point tracker. A gaussian distribution is being used to
     * calculate the offset.
     */
    private val gaussian = tree(PointProcessorGaussian(this))

    /**
     * This will allow the point to stay at a certain position when the minimum threshold is not reached.
     */
    private val lazy = tree(PointProcessorLazy(this))

    /**
     * This will allow the point to be delayed until the ticks expire.
     */
    private val delay = tree(PointProcessorDelay(this))

    private val processors = arrayOf(delay, lazy, gaussian)

    /**
     * The point tracker is being used to track a certain point of an entity.
     *
     * @param entity The entity we want to track.
     */
    fun findPoint(eyes: Vec3, entity: Entity, ticks: Int = 0): PointInsideBox {
        // Predict target position
        val targetPos = PlayerSimulationCache.extrapolate(entity)
            .getPositionInTicks(ticks.toDouble())

        // Project points onto box
        val box = entity.getBoundingBoxAt(targetPos)
            // Support [ModuleHitbox]
            .inflate(entity.pickRadius.toDouble())
        val points = box.getPoints(eyes)

        val bestHitVector = points.minByOrNull { it.distanceToSqr(eyes) }
            ?: box.getPseudoClosest(eyes)
        val worstHitVector = points.maxByOrNull { it.distanceToSqr(eyes) }
            ?: box.getPseudoFurthest(eyes)

        // Filter exempts
        val predicateContext = ExemptContext(box, bestHitVector, worstHitVector)
        val predicates = predicateBoxParts + predicateBestHitVector
        val pointsWithExempts = points.filter { point ->
            predicates.none { predicate -> predicate.predicate(predicateContext, point) }
        }

        parent.debugGeometry("Points") {
            DebugCollection(points.map { point ->
                val percentage = calculateDistancePercentage(point, eyes, bestHitVector, worstHitVector)
                val color = if (point !in pointsWithExempts) {
                    Color4b.MAGENTA
                } else {
                    Color4b.GREEN.interpolateTo(Color4b.RED, percentage)
                }.fade(1.0f - percentage)
                DebuggedPoint(point, color, 0.05)
            })
        }

        val pos = pointsWithExempts.minByOrNull { it.distanceToSqr(eyes) } ?: bestHitVector
        var point = PointInsideBox(pos, box)
        for (processor in processors) {
            if (processor.enabled) {
                point = processor.process(point)
            }
        }
        return aim()?.adjust(point, eyes) { candidate ->
            predicates.any { it.predicate(predicateContext, candidate) }
        } ?: point
    }

    fun findRotation(
        entity: Entity,
        range: Float,
        wallsRange: Float,
        keep: Rotation? = null,
        throughWalls: Boolean = false,
    ): RotationWithVector? {
        if (keep != null) {
            isLookingAtEntity(player, entity, keep, range.toDouble(), throughWallsRange = wallsRange.toDouble())?.let {
                return RotationWithVector(keep, it.location)
            }
        }

        val eyes = player.eyePosition
        val point = findPoint(eyes, entity)
        parent.debugGeometry("Box") { DebuggedBox(point.box, Color4b.ORANGE.with(a = 90)) }
        parent.debugGeometry("Point") { DebuggedPoint(point.pos, Color4b.WHITE, size = 0.1) }

        val preference = LeastDifferencePreference.leastDifferenceToLastPoint(eyes, point.pos)
        fun search(wallsRange: Float) = raytraceBox(
            eyes, point.box, range.toDouble(), wallsRange.toDouble(), rotationPreference = preference
        )
        return search(wallsRange) ?: if (throughWalls) search(range) else null
    }

    private fun AABB.getPoints(eyes: Vec3) = buildList {
        projectPointsOnBox(eyes, this@getPoints) { point ->
            add(point)
        }
    }

    private fun AABB.getPseudoClosest(eyes: Vec3) = getNearestPoint(eyes)

    private fun AABB.getPseudoFurthest(eyes: Vec3) = Vec3(
        farthestAxis(eyes.x, minX, maxX),
        farthestAxis(eyes.y, minY, maxY),
        farthestAxis(eyes.z, minZ, maxZ),
    )

    private fun farthestAxis(value: Double, min: Double, max: Double): Double {
        val distToMin = abs(value - min)
        val distToMax = abs(value - max)
        return if (distToMin > distToMax) min else max
    }

    // For debug visuals
    private fun calculateDistancePercentage(point: Vec3, eyes: Vec3, bestHitVector: Vec3,
                                            worstHitVector: Vec3
    ): Float {
        val pointDistance = point.distanceTo(eyes)
        val bestDistance = bestHitVector.distanceTo(eyes)
        val worstDistance = worstHitVector.distanceTo(eyes)
        return ((pointDistance - bestDistance) / (worstDistance - bestDistance)).toFloat().coerceIn(0.0F, 1.0F)
    }

}
