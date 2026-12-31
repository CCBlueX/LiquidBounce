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

import net.minecraft.world.entity.LivingEntity
import net.ccbluex.liquidbounce.features.module.modules.combat.automace.AutoMaceFlightModels.GlideForecast
import net.ccbluex.liquidbounce.utils.aiming.RotationManager
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.minecraft.client.player.LocalPlayer
import net.minecraft.world.effect.MobEffects
import net.minecraft.world.entity.ai.attributes.Attributes
import net.minecraft.world.level.ClipContext
import net.minecraft.world.phys.Vec3
import kotlin.math.abs
import kotlin.math.pow

private fun hasStandardGravity(p: LocalPlayer) =
    abs(p.getAttributeValue(Attributes.GRAVITY) - LivingEntity.DEFAULT_BASE_GRAVITY) < 1e-5 &&
        !p.hasEffect(MobEffects.SLOW_FALLING)

internal fun forecastGlide(p: LocalPlayer, rotation: Rotation): GlideForecast? {
    val current = RotationManager.currentRotation
    if (!hasStandardGravity(p) || current != null && rotation.directionAngleTo(current) >= 12) return null
    val velocity = p.deltaMovement
    val forecast = AutoMaceFlightModels.glideForecast(velocity, rotation.yaw) ?: return null
    return forecast.takeIf { p.level().noCollision(p, p.boundingBox.expandTowards(it.displacement)) }
}

internal fun shouldDismount(
    offset: Vec3,
    targetMotion: Vec3,
    velocity: Vec3,
    forecast: GlideForecast,
    reach: Double,
): Boolean {
    val now = dropMiss(offset, targetMotion, velocity)
    if (now > reach * .9) return false
    val after = offset.add(targetMotion.scale(AutoMaceFlightModels.GLIDE_TICKS.toDouble()))
        .subtract(forecast.displacement)
    return after.y > -2.75 || now <= dropMiss(after, targetMotion, forecast.velocity) + .12
}

private fun dropMiss(initialOffset: Vec3, targetMotion: Vec3, initialVelocity: Vec3): Double {
    var offset = initialOffset
    var velocity = initialVelocity
    var miss = Double.POSITIVE_INFINITY
    repeat(16) {
        offset = offset.add(targetMotion).subtract(velocity)
        if (offset.y > .5) return miss
        if (offset.y >= -2.75) miss = minOf(miss, offset.horizontalDistance())
        velocity = nextMotion(velocity, false)
    }
    return miss
}

internal fun neuralLunge(
    p: LocalPlayer,
    geometric: Rotation,
    targetOffset: Vec3,
    travel: Double,
    level: Int,
): Rotation {
    if (p.onGround() || !hasStandardGravity(p)) return geometric
    val feet = p.position()
    val floor = p.level().clip(ClipContext(feet, feet.add(0.0, -6.0, 0.0),
        ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p))
    val height = feet.y - floor.location.y
    val desired = targetOffset.scale((1 - .91.pow(4)) / (.09 * travel))
    var bestPitch = geometric.pitch
    var best = Double.POSITIVE_INFINITY
    for (offset in -20..20 step 10) {
        val pitch = (geometric.pitch + offset).coerceIn(0f, 79f)
        val prediction = AutoMaceFlightModels.lungeDisplacement(
            p.deltaMovement, geometric.yaw, pitch, level, height,
        ) ?: continue
        if (!p.level().noCollision(p, p.boundingBox.expandTowards(prediction))) continue
        val error = desired.subtract(prediction).horizontalDistanceSqr() + abs(offset) * .001
        if (error < best) {
            best = error
            bestPitch = pitch
        }
    }
    return Rotation(geometric.yaw, bestPitch)
}
