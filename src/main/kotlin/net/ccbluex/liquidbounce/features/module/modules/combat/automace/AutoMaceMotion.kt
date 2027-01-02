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
package net.ccbluex.liquidbounce.features.module.modules.combat.automace

import net.ccbluex.agent.world.block.Shapes
import net.ccbluex.agent.world.block.Blocks
import net.ccbluex.agent.v26_3.toMinecraft
import net.ccbluex.agent.v26_3.toAgent
import net.ccbluex.agent.simulation.PlayerMotion
import net.ccbluex.agent.simulation.BlockGrid
import net.minecraft.world.entity.LivingEntity
import net.ccbluex.liquidbounce.features.module.modules.combat.automace.AutoMaceFlightPlan.Landing
import net.minecraft.world.phys.Vec3

internal fun jumpMotion(ticks: Int, previous: Vec3): Vec3 = when (ticks) {
    0 -> Vec3.ZERO
    1 -> Vec3(0.0, LivingEntity.BASE_JUMP_POWER.toDouble(), 0.0)
    else -> nextMotion(previous, false)
}

internal fun shotTravelTicks(offset: Vec3, motion: Vec3): Int {
    val dot = offset.dot(motion)
    val a = 2.25 - motion.lengthSqr()
    return Math.round((Math.sqrt(dot * dot + a * offset.lengthSqr()) - dot) / a).toInt()
}

internal fun travel(t: Int): Double {
    return DRAG * (1 - Math.pow(DRAG, (t).toDouble())) / (1 - DRAG)
}

internal fun position(initialVelocity: Vec3, t: Int): Vec3 {
    val travel: Double = travel(t)
    return initialVelocity.scale(travel).add(0.0, -0.1 - TERMINAL * (t - travel), 0.0)
}

internal fun initialVelocity(observed: Vec3, ticks: Int): Vec3 {
    return observed
        .add(0.0, TERMINAL, 0.0)
        .scale(1 / Math.pow(DRAG, (ticks).toDouble()))
        .add(0.0, -TERMINAL, 0.0)
}

internal fun apex(vy: Double): Int {
    return if (vy <= 0) {
        0
    } else {
        (Math.floor(Math.log(TERMINAL / (vy + TERMINAL)) / Math.log(DRAG))).toInt()
    }
}

private class AutoMaceFlightTerrain(private val flatGround: Boolean) : BlockGrid {
    override fun state(x: Int, y: Int, z: Int) =
        if (flatGround && y == -1) Blocks.STONE.defaultBlockState() else Blocks.AIR.defaultBlockState()

    override fun shape(x: Int, y: Int, z: Int) =
        if (flatGround && y == -1) Shapes.block() else Shapes.empty()
}

private val airForecast = ThreadLocal.withInitial { PlayerMotion(AutoMaceFlightTerrain(false)) }
private val groundForecast = ThreadLocal.withInitial { PlayerMotion(AutoMaceFlightTerrain(true)) }

internal fun nextMotion(motion: Vec3, grounded: Boolean): Vec3 {
    val simulation = if (grounded) groundForecast.get() else airForecast.get()
    simulation.reset(Vec3.ZERO.toAgent(), motion.toAgent(), grounded)
    simulation.tick(yRot = 0f, forward = 0, strafe = 0, jump = false, sprint = false)
    val next = simulation.deltaMovement.toMinecraft()
    return if (grounded) Vec3(next.x, 0.0, next.z) else next
}

internal fun landing(origin: Vec3, initialMotion: Vec3, height: Double, elapsed: Int): Landing? {
    val simulation = groundForecast.get()
    simulation.reset(Vec3(0.0, height, 0.0).toAgent(), initialMotion.toAgent(), onGround = false)
    for (tick in 1..36) {
        simulation.tick(yRot = 0f, forward = 0, strafe = 0, jump = false, sprint = false)
        if (simulation.onGround) {
            val displacement = simulation.position.toMinecraft().subtract(0.0, height, 0.0)
            return Landing(elapsed + tick, origin.add(displacement))
        }
    }
    return null
}
