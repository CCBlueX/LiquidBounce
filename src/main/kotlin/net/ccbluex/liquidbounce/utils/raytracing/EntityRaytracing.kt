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
package net.ccbluex.liquidbounce.utils.raytracing

import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.client.mc
import net.ccbluex.liquidbounce.utils.entity.serverPosition
import net.ccbluex.liquidbounce.utils.math.fma
import net.ccbluex.liquidbounce.utils.math.sq
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EntitySelector
import net.minecraft.world.entity.projectile.ProjectileUtil
import net.minecraft.world.phys.EntityHitResult
import net.minecraft.world.phys.Vec3
import java.util.function.Predicate
import kotlin.math.min

fun Entity.findEntityInCrosshair(
    range: Double,
    rotation: Rotation,
    throughWallsRange: Double = range,
    predicate: Predicate<Entity>? = null,
): EntityHitResult? {
    val cameraVec = eyePosition
    val rotationVec = rotation.viewVector

    val end = cameraVec.fma(range, rotationVec)
    val box = boundingBox.expandTowards(rotationVec.scale(range)).inflate(1.0, 1.0, 1.0)

    val hitResult = ProjectileUtil.getEntityHitResult(
        this,
        cameraVec,
        end,
        box,
        if (predicate != null) EntitySelector.CAN_BE_PICKED.and(predicate) else EntitySelector.CAN_BE_PICKED,
        range.sq()
    )

    return hitResult?.takeIf { entityHit ->
        val distanceSqr = cameraVec.distanceToSqr(entityHit.location)

        distanceSqr <= throughWallsRange.sq() ||
            distanceSqr <= range.sq() && hasLineOfSight(cameraVec, entityHit.location, this)
    }
}

fun findEntityInCrosshair(
    range: Double,
    rotation: Rotation,
    throughWallsRange: Double = range,
    predicate: Predicate<Entity>? = null,
): EntityHitResult? = mc.cameraEntity?.findEntityInCrosshair(range, rotation, throughWallsRange, predicate)

fun Entity.isWithinServerBox(eyes: Vec3, rotation: Rotation, reach: Double): Boolean {
    val lag = serverPosition.subtract(position())
    val distance = lag.length()
    if (distance <= 1.0E-4) {
        return true
    }
    val maxShift = min(0.09, bbWidth * 0.15)
    val shift = lag.scale(min(distance * 0.25, maxShift) / distance)
    val box = boundingBox.move(shift).inflate(pickRadius.toDouble())
    return box.contains(eyes) || box.clip(eyes, eyes.fma(reach, rotation.viewVector)).isPresent
}

/**
 * Ray-traces from the current camera entity and returns a hit result when the traced entity equals [toEntity].
 *
 * @param toEntity target entity that must be hit by the ray.
 * @param range maximum ray-trace distance.
 * @param rotation yaw/pitch used to build the ray direction.
 */
fun isLookingAtEntity(
    toEntity: Entity,
    range: Double,
    rotation: Rotation,
) = findEntityInCrosshair(range, rotation) { entity ->
    entity === toEntity
}

/**
 * Ray-traces from [fromEntity] and validates whether [toEntity] is hit with the given [rotation].
 *
 * @param fromEntity entity whose eye position is used as ray origin.
 * @param toEntity target entity that must be hit by the ray.
 * @param rotation yaw/pitch used to build the ray direction.
 * @param range maximum non-wall-bypass distance.
 * @param throughWallsRange distance that is allowed without line-of-sight.
 */
fun isLookingAtEntity(
    fromEntity: Entity? = mc.cameraEntity,
    toEntity: Entity,
    rotation: Rotation,
    range: Double,
    throughWallsRange: Double = range,
): EntityHitResult? = fromEntity?.findEntityInCrosshair(range, rotation, throughWallsRange) { entity ->
    entity === toEntity
}
