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

import kotlin.jvm.optionals.getOrNull
import net.ccbluex.liquidbounce.utils.aiming.RotationManager
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.kotlin.Priority
import net.ccbluex.liquidbounce.utils.math.getNearestPoint
import net.minecraft.client.player.LocalPlayer
import net.minecraft.world.level.ClipContext
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3

internal fun ModuleAutoMace.aimForStrike(p: LocalPlayer, reach: Double) {

    var eye: Vec3 = p.getEyePosition()
    if (p.getDeltaMovement().y < 0) eye = eye.add(p.getDeltaMovement())
    aimForStrike(reach, eye, checkNotNull(target).boundingBox)
}

internal fun ModuleAutoMace.aimForStrike(reach: Double, eye: Vec3, box: AABB) {
    var point: Vec3 = box.getCenter()
    if (eye.distanceToSqr(point) > reach * reach) {

        val near: Vec3 = box.getNearestPoint(eye)
        val clearance: Double = reach - eye.distanceTo(near)
        point = near.lerp(point, Math.clamp(clearance / near.distanceTo(point), 0.05, 1.0))
    }
    aim(Rotation.lookingAt(point, eye))
}

internal fun ModuleAutoMace.canStrike(p: LocalPlayer, reach: Double): Boolean {
    return canStrike(p, reach, checkNotNull(target).getBoundingBox())
}

internal fun ModuleAutoMace.canStrike(p: LocalPlayer, reach: Double, box: AABB): Boolean {

    val eye: Vec3 = p.getEyePosition()
    if (box.contains(eye)) return true
    if (box.distanceToSqr(eye) > reach * reach) return false
    val look: Rotation = RotationManager.actualServerRotation
    val end: Vec3 = eye.add(Vec3.directionFromRotation(look.pitch, look.yaw).scale(reach))
    val hit = box.clip(eye, end).getOrNull()
    return hit != null &&
        p.level()
            .clip(ClipContext(eye, hit, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p))
            .getType() == HitResult.Type.MISS
}

internal fun ModuleAutoMace.aim(rotation: Rotation) =
    rotations.rotateTo(rotation, Priority.IMPORTANT_FOR_USAGE_3, considerInventory = true)

internal fun ModuleAutoMace.aimProjectile(rotation: Rotation) =
    rotations.rotateTo(rotation, Priority.IMPORTANT_FOR_USAGE_3, considerInventory = true, tolerance = 0.5f).let {
        it.isMetByServer && it.isMetBy(RotationManager.actualServerRotation)
    }
