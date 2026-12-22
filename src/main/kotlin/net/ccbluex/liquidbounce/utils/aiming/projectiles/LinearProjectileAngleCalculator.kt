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
import net.ccbluex.liquidbounce.utils.entity.lastPos
import net.ccbluex.liquidbounce.utils.math.withLength
import net.ccbluex.liquidbounce.utils.render.trajectory.TrajectoryInfo
import net.minecraft.world.entity.EntityDimensions
import net.minecraft.world.entity.projectile.ProjectileUtil
import net.minecraft.world.phys.Vec3
import kotlin.math.ceil

object LinearProjectileAngleCalculator : ProjectileAngleCalculator {
    override fun calculateAngleFor(
        projectileInfo: TrajectoryInfo,
        sourcePos: Vec3,
        targetPosFunction: PositionExtrapolation,
        targetShape: EntityDimensions,
    ): Rotation? {
        val speed = projectileInfo.initialVelocity
        val margin = ProjectileUtil.DEFAULT_ENTITY_HIT_RESULT_MARGIN.toDouble()
        val inherited = if (projectileInfo.copiesPlayerVelocity) {
            player.position().subtract(player.lastPos).multiply(1.0, if (player.onGround()) 0.0 else 1.0, 1.0)
        } else {
            Vec3.ZERO
        }

        fun boxIn(ticks: Int) = targetShape.makeBoundingBox(targetPosFunction.getPositionInTicks(ticks.toDouble()))

        fun hits(step: Vec3, around: Int, shift: Vec3) = (maxOf(around - 1, 1)..around + 1).any { ticks ->
            val box = boxIn(ticks)
            val from = sourcePos.add(step.scale(ticks - 1.0)).add(shift)
            val to = from.add(step)

            box.inflate(margin).clip(from, to).isPresent && box.clip(from.subtract(step), to.add(step)).isPresent
        }

        val distance = targetPosFunction.getPositionInTicks(0.0).distanceTo(sourcePos)

        for (ticks in 1..ceil(distance / speed * 1.25).toInt()) {
            val thrust = boxIn(ticks).center.subtract(sourcePos).subtract(inherited.scale(ticks.toDouble()))
                .withLength(speed)
            val step = thrust.add(inherited)
            val slack = step.withLength(margin)

            if (hits(step, ticks, slack) && hits(step, ticks, slack.reverse())) {
                return Rotation.fromRotationVec(thrust)
            }
        }

        return null
    }
}
