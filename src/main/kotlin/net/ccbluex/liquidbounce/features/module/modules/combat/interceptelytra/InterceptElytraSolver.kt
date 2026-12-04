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

import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.minecraft.world.item.WindChargeItem
import net.minecraft.world.phys.Vec3
import kotlin.math.abs
import kotlin.math.sqrt

object InterceptElytraSolver {

    val WIND_CHARGE_SPEED = WindChargeItem.PROJECTILE_SHOOT_POWER.toDouble()

    private const val EPSILON = 1e-9

    data class WindChargeSolution(
        val rotation: Rotation,
        val flightTicks: Double,
    )

    fun solveWindChargeIntercept(
        eye: Vec3,
        ownVelocity: Vec3,
        targetPos: Vec3,
        targetVelocity: Vec3,
        maxFlightTicks: Double,
    ): WindChargeSolution? {
        if (!eye.isFinite() || !ownVelocity.isFinite() || !targetPos.isFinite() || !targetVelocity.isFinite()) {
            return null
        }

        val delta = targetPos.subtract(eye)
        val constantTerm = delta.lengthSqr()

        if (constantTerm < EPSILON) {
            return null
        }

        val relativeVelocity = targetVelocity.subtract(ownVelocity)
        val quadraticCoefficient = relativeVelocity.lengthSqr() - WIND_CHARGE_SPEED * WIND_CHARGE_SPEED
        val linearCoefficient = 2.0 * delta.dot(relativeVelocity)

        val flightTicks = solveFlightTime(quadraticCoefficient, linearCoefficient, constantTerm)
            ?: return null

        val direction = delta.add(relativeVelocity.scale(flightTicks)).scale(1.0 / (WIND_CHARGE_SPEED * flightTicks))

        val solvable = flightTicks in 0.5..maxFlightTicks &&
            abs(direction.length() - 1.0) <= 1e-3

        return if (solvable) {
            WindChargeSolution(Rotation.fromRotationVec(direction), flightTicks)
        } else {
            null
        }
    }

    private fun solveFlightTime(a: Double, b: Double, c: Double): Double? {
        if (abs(a) <= EPSILON) {
            if (b >= 0.0) {
                return null
            }

            return -c / b
        }

        val discriminant = b * b - 4.0 * a * c
        if (discriminant < 0.0) {
            return null
        }

        val root = sqrt(discriminant)
        val first = (-b - root) / (2.0 * a)
        val second = (-b + root) / (2.0 * a)

        return when {
            first > 0.0 && second > 0.0 -> minOf(first, second)
            first > 0.0 -> first
            second > 0.0 -> second
            else -> null
        }
    }

    fun predictGliderLinear(targetPos: Vec3, targetVelocity: Vec3, ticks: Double, multiplier: Double = 1.0): Vec3 =
        targetPos.add(targetVelocity.scale(ticks * multiplier))

    fun estimateFlightTicks(distance: Double): Double = distance / WIND_CHARGE_SPEED

    private fun Vec3.isFinite(): Boolean = x.isFinite() && y.isFinite() && z.isFinite()
}
