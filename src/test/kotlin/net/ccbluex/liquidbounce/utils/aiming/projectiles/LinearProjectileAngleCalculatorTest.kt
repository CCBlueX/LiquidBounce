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
import net.ccbluex.liquidbounce.utils.render.trajectory.TrajectoryInfo
import net.minecraft.world.entity.EntityDimensions
import net.minecraft.world.entity.projectile.ProjectileUtil
import net.minecraft.world.phys.Vec3
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LinearProjectileAngleCalculatorTest {

    private val projectile = TrajectoryInfo.WIND_CHARGE.copy(copiesPlayerVelocity = false)
    private val source = Vec3(0.0, 1.0, 0.0)
    private val shape = EntityDimensions.fixed(0.6f, 0.6f)

    @Test
    fun `a still target is aimed at its center`() {
        val direction = assertNotNull(aim(Vec3(20.0, 0.7, 0.0), Vec3.ZERO)).directionVector

        assertEquals(1.0, direction.x, 1e-6)
        assertEquals(0.0, direction.y, 1e-6)
        assertEquals(0.0, direction.z, 1e-6)
    }

    @Test
    fun `the projectile enters the box of a moving target in the tick the target is there`() {
        val velocities = listOf(Vec3(0.0, 0.0, 0.9), Vec3(-1.1, -0.4, 0.2), Vec3(0.3, 0.1, 0.3), Vec3(-0.5, 0.2, -0.8))
        var aimed = 0

        for (velocity in velocities) {
            for (distance in 12..30) {
                val start = Vec3(distance.toDouble(), 7.0, -4.0)
                val step = (aim(start, velocity) ?: continue).directionVector.scale(projectile.initialVelocity)
                val hits = (1..40).any { tick ->
                    val from = source.add(step.scale(tick - 1.0))
                    shape.makeBoundingBox(start.add(velocity.scale(tick.toDouble())))
                        .inflate(ProjectileUtil.DEFAULT_ENTITY_HIT_RESULT_MARGIN.toDouble())
                        .clip(from, from.add(step))
                        .isPresent
                }

                assertTrue(hits, "missed a target moving $velocity from $start")
                aimed++
            }
        }

        assertTrue(aimed > velocities.size * 6, "only $aimed targets got an angle")
    }

    @Test
    fun `a target that flies into the projectile between two ticks has no angle`() {
        val velocity = Vec3(-1.1, 0.0, 0.0)

        assertNull(aim(Vec3(19.3, 0.7, 0.0), velocity))
        assertNotNull(aim(Vec3(20.6, 0.7, 0.0), velocity))
    }

    @Test
    fun `a target that outruns the projectile has no angle`() {
        assertNull(aim(Vec3(20.0, 1.0, 0.0), Vec3(2.0, 0.0, 0.0)))
    }

    private fun aim(position: Vec3, velocity: Vec3) = LinearProjectileAngleCalculator.calculateAngleFor(
        projectile,
        source,
        PositionExtrapolation.linear(position, velocity),
        shape,
    )
}
