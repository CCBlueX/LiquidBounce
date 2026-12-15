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

import net.ccbluex.liquidbounce.config.types.group.ModeValueGroup
import net.ccbluex.liquidbounce.config.types.group.ValueGroup
import net.ccbluex.liquidbounce.event.EventListener
import net.ccbluex.liquidbounce.features.module.modules.render.debug.DebugCollection
import net.ccbluex.liquidbounce.features.module.modules.render.debug.DebugColors
import net.ccbluex.liquidbounce.features.module.modules.render.debug.DebuggedBox
import net.ccbluex.liquidbounce.features.module.modules.render.debug.DebuggedGeometry
import net.ccbluex.liquidbounce.features.module.modules.render.debug.DebuggedPoint
import net.ccbluex.liquidbounce.features.module.modules.render.debug.debugGeometry
import net.ccbluex.liquidbounce.render.engine.type.Color4b
import net.ccbluex.liquidbounce.utils.aiming.aim.Aim
import net.ccbluex.liquidbounce.utils.aiming.features.processors.anglesmooth.AngleSmooth
import net.ccbluex.liquidbounce.utils.aiming.point.exempts.ExemptBestHitVector
import net.ccbluex.liquidbounce.utils.aiming.point.exempts.ExemptBoxPart
import net.ccbluex.liquidbounce.utils.aiming.point.exempts.ExemptContext
import net.ccbluex.liquidbounce.utils.aiming.point.features.PointProcessorDelay
import net.ccbluex.liquidbounce.utils.aiming.point.features.PointProcessorGaussian
import net.ccbluex.liquidbounce.utils.aiming.point.features.PointProcessorLazy
import net.ccbluex.liquidbounce.utils.aiming.utils.projectPointsOnBox
import net.ccbluex.liquidbounce.utils.entity.PlayerSimulationCache
import net.ccbluex.liquidbounce.utils.entity.getBoundingBoxAt
import net.ccbluex.liquidbounce.utils.math.getFurthestPoint
import net.ccbluex.liquidbounce.utils.math.getNearestPoint
import net.minecraft.world.entity.Entity
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3

class PointTracker(
    private val parent: EventListener,
    group: ValueGroup,
    private val aim: ModeValueGroup<Aim>,
) {

    private val predicateBoxParts by group.multiEnumChoice<ExemptBoxPart>("ExemptBoxParts")
    private val predicateBestHitVector = group.tree(ExemptBestHitVector(parent))
    private val gaussian = group.tree(PointProcessorGaussian(parent))
    private val lazy = group.tree(PointProcessorLazy(parent))
    private val delay = group.tree(PointProcessorDelay(parent))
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
            ?: box.getNearestPoint(eyes)
        val worstHitVector = points.maxByOrNull { it.distanceToSqr(eyes) }
            ?: box.getFurthestPoint(eyes)

        // Filter exempts
        val predicateContext = ExemptContext(box, bestHitVector, worstHitVector)
        val predicates = predicateBoxParts + predicateBestHitVector
        val pointsWithExempts = points.filter { point ->
            predicates.none { predicate -> predicate.predicate(predicateContext, point) }
        }

        val pos = pointsWithExempts.minByOrNull { it.distanceToSqr(eyes) } ?: bestHitVector
        val isExempt = { point: Vec3 -> predicates.any { it.predicate(predicateContext, point) } }
        var point = PointInsideBox(pos, box)
        if (aim.activeMode is AngleSmooth) {
            for (processor in processors) {
                if (processor.enabled) {
                    point = processor.process(point)
                }
            }
        }
        val chosen = aim.activeMode.adjust(point, eyes, isExempt)

        parent.debugGeometry("Point") {
            DebugCollection(buildList<DebuggedGeometry> {
                add(DebuggedBox(box, Color4b.TRANSPARENT, DebugColors.GOAL))
                points.filter(isExempt).mapTo(this) { DebuggedPoint(it, DebugColors.EXEMPT, 0.07) }
                add(DebuggedPoint(chosen.pos, DebugColors.GOAL, 0.1))
            })
        }

        return chosen
    }

    private fun AABB.getPoints(eyes: Vec3) = buildList {
        projectPointsOnBox(eyes, this@getPoints) { point ->
            add(point)
        }
    }

}
