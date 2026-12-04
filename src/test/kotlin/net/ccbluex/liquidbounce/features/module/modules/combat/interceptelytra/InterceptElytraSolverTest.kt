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
package net.ccbluex.liquidbounce.features.module.modules.combat.interceptelytra

import net.ccbluex.liquidbounce.features.module.modules.combat.interceptelytra.InterceptElytraSolver.WIND_CHARGE_SPEED
import net.ccbluex.liquidbounce.features.module.modules.combat.interceptelytra.InterceptElytraSolver.solveWindChargeIntercept
import net.minecraft.world.phys.Vec3
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class InterceptElytraSolverTest {

    private val eye = Vec3(0.0, 1.0, 0.0)
    private val ownVelocity = Vec3.ZERO

    @Test
    fun `static target straight ahead solves to straight aim`() {
        val solution = solve(eye, Vec3(20.0, 1.0, 0.0), Vec3.ZERO)

        assertNotNull(solution)
        assertEquals(20.0 / WIND_CHARGE_SPEED, solution.flightTicks, 1e-9)
        assertVecEquals(Vec3(1.0, 0.0, 0.0), solution.rotation.directionVector, 1e-4)
    }

    @Test
    fun `static target above solves correct pitch`() {
        val solution = solve(eye, Vec3(0.0, 11.0, 0.0), Vec3.ZERO)

        assertNotNull(solution)
        assertVecEquals(Vec3(0.0, 1.0, 0.0), solution.rotation.directionVector, 1e-4)
        assertImpactMatchesTarget(solution, Vec3(0.0, 11.0, 0.0), Vec3.ZERO)
    }

    @Test
    fun `moving target head-on produces leading aim`() {
        val targetPos = Vec3(20.0, 1.0, 0.0)
        val targetVelocity = Vec3(-1.0, 0.0, 0.0)
        val solution = solve(eye, targetPos, targetVelocity)

        assertNotNull(solution)
        assertTrue(solution.flightTicks < 20.0 / WIND_CHARGE_SPEED)
        assertImpactMatchesTarget(solution, targetPos, targetVelocity)
    }

    @Test
    fun `target moving sideways faster than projectile returns null`() {
        assertNull(solve(eye, Vec3(20.0, 1.0, 0.0), Vec3(0.0, 2.0, 0.0)))
    }

    @Test
    fun `target closing at exactly projectile speed uses linear branch`() {
        val targetPos = Vec3(20.0, 1.0, 0.0)
        val targetVelocity = Vec3(-WIND_CHARGE_SPEED, 0.0, 0.0)
        val solution = solve(eye, targetPos, targetVelocity)

        assertNotNull(solution)
        assertEquals(20.0 / 3.0, solution.flightTicks, 1e-9)
        assertImpactMatchesTarget(solution, targetPos, targetVelocity)
    }

    @Test
    fun `linear branch with separating geometry returns null`() {
        assertNull(solve(eye, Vec3(20.0, 1.0, 0.0), Vec3(WIND_CHARGE_SPEED, 0.0, 0.0)))
    }

    @Test
    fun `target at eye position returns null`() {
        assertNull(solve(eye, eye, Vec3.ZERO))
    }

    @Test
    fun `target escaping away faster than projectile returns null`() {
        assertNull(solve(eye, Vec3(20.0, 1.0, 0.0), Vec3(2.0, 0.0, 0.0)))
    }

    @Test
    fun `flight time beyond max returns null`() {
        assertNull(solve(eye, Vec3(200.0, 1.0, 0.0), Vec3.ZERO, maxFlightTicks = 30.0))
    }

    @Test
    fun `fast head-on target returns the earliest root value`() {
        val targetPos = Vec3(20.0, 1.0, 0.0)
        val targetVelocity = Vec3(-2.0, 0.0, 0.0)
        val solution = solve(eye, targetPos, targetVelocity)

        assertNotNull(solution)
        assertEquals(5.714, solution.flightTicks, 1e-3)
        assertImpactMatchesTarget(solution, targetPos, targetVelocity)
    }

    @Test
    fun `slow sideways target solves with the positive root`() {
        val targetPos = Vec3(20.0, 1.0, 0.0)
        val targetVelocity = Vec3(0.0, 0.0, 0.5)
        val solution = solve(eye, targetPos, targetVelocity)

        assertNotNull(solution)
        assertEquals(14.142, solution.flightTicks, 1e-3)
        assertImpactMatchesTarget(solution, targetPos, targetVelocity)
    }

    @Test
    fun `flight time below minimum returns null`() {
        assertNull(solve(eye, Vec3(0.3, 1.0, 0.0), Vec3.ZERO))
    }

    @Test
    fun `flight time exactly at minimum returns solution`() {
        val solution = solve(eye, Vec3(0.75, 1.0, 0.0), Vec3.ZERO)

        assertNotNull(solution)
        assertEquals(0.5, solution.flightTicks, 1e-9)
    }

    @Test
    fun `flight time exactly at maximum returns solution`() {
        val solution = solve(eye, Vec3(45.0, 1.0, 0.0), Vec3.ZERO, maxFlightTicks = 30.0)

        assertNotNull(solution)
        assertEquals(30.0, solution.flightTicks, 1e-9)
    }

    @Test
    fun `solver uses the thrower's raw vertical velocity without ground zeroing`() {
        val targetPos = Vec3(20.0, 1.0, 0.0)
        val own = Vec3(0.0, 1.0, 0.0)
        val solution = solve(eye, targetPos, Vec3.ZERO, ownVelocity = own)

        assertNotNull(solution)
        assertEquals(17.889, solution.flightTicks, 1e-3)
        assertImpactMatchesTarget(solution, targetPos, Vec3.ZERO, own)
    }

    @Test
    fun `non-finite input returns null`() {
        assertNull(solve(eye, Vec3(Double.NaN, 1.0, 0.0), Vec3.ZERO))
        assertNull(solve(Vec3(Double.POSITIVE_INFINITY, 0.0, 0.0), Vec3(20.0, 1.0, 0.0), Vec3.ZERO))

        val infiniteOwn = Vec3(Double.POSITIVE_INFINITY, 0.0, 0.0)
        assertNull(solve(eye, Vec3(20.0, 1.0, 0.0), Vec3(Double.NaN, 0.0, 0.0)))
        assertNull(solve(eye, Vec3(20.0, 1.0, 0.0), Vec3.ZERO, ownVelocity = infiniteOwn))
    }

    @Test
    fun `float rotation round trip keeps the solved shot on target`() {
        val targetPos = Vec3(30.0, 3.0, -12.0)
        val targetVelocity = Vec3(-0.7, 0.1, 0.4)
        val own = Vec3(0.3, 0.0, -0.2)
        val solution = assertNotNull(solve(eye, targetPos, targetVelocity, ownVelocity = own))

        val velocity = solution.rotation.directionVector
            .scale(WIND_CHARGE_SPEED)
            .add(own)

        val relative = velocity.subtract(targetVelocity)
        val approachTime = targetPos.subtract(eye).dot(relative) / relative.lengthSqr()
        val closestDistance = eye.add(velocity.scale(approachTime))
            .distanceTo(targetPos.add(targetVelocity.scale(approachTime)))

        assertTrue(closestDistance < 1e-2, "closest approach was $closestDistance blocks")
        assertEquals(solution.flightTicks, approachTime, 1e-3)
    }

    @Test
    fun `own velocity is inherited by the projectile`() {
        val targetPos = Vec3(20.0, 1.0, 0.0)
        val own = Vec3(1.0, 0.0, 0.0)
        val solution = solve(eye, targetPos, Vec3.ZERO, ownVelocity = own)

        assertNotNull(solution)
        assertImpactMatchesTarget(solution, targetPos, Vec3.ZERO, own)
    }

    private fun solve(
        eye: Vec3,
        targetPos: Vec3,
        targetVelocity: Vec3,
        ownVelocity: Vec3 = Vec3.ZERO,
        maxFlightTicks: Double = 60.0,
    ) = solveWindChargeIntercept(eye, ownVelocity, targetPos, targetVelocity, maxFlightTicks)

    private fun assertImpactMatchesTarget(
        solution: InterceptElytraSolver.WindChargeSolution,
        targetPos: Vec3,
        targetVelocity: Vec3,
        ownVelocity: Vec3 = Vec3.ZERO,
    ) {
        val projectileVelocity = solution.rotation.directionVector.scale(WIND_CHARGE_SPEED).add(ownVelocity)
        val impact = eye.add(projectileVelocity.scale(solution.flightTicks))
        val expected = targetPos.add(targetVelocity.scale(solution.flightTicks))

        assertVecEquals(expected, impact, 5e-3)
    }

    private fun assertVecEquals(expected: Vec3, actual: Vec3, delta: Double) {
        assertEquals(expected.x, actual.x, delta)
        assertEquals(expected.y, actual.y, delta)
        assertEquals(expected.z, actual.z, delta)
    }
}
