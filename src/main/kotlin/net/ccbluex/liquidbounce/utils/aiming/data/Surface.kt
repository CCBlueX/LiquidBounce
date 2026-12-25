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
package net.ccbluex.liquidbounce.utils.aiming.data

import net.ccbluex.fastutil.mapToArray
import net.ccbluex.fastutil.mapToFloatArray
import net.ccbluex.liquidbounce.features.addon.AddonApi
import net.ccbluex.liquidbounce.utils.aiming.utils.RotationUtil.angleDifference
import net.ccbluex.liquidbounce.utils.math.firstHit
import net.ccbluex.liquidbounce.utils.math.fma
import net.ccbluex.liquidbounce.utils.math.vertices
import net.ccbluex.liquidbounce.utils.raytracing.hasLineOfSight
import net.minecraft.world.entity.Entity
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3

@AddonApi
open class Surface @JvmOverloads constructor(
    val box: AABB,
    val throughWalls: Boolean = false,
) {

    @AddonApi
    open fun isHitBy(eyes: Vec3, rotation: Rotation): Boolean {
        if (box.contains(eyes)) {
            return true
        }

        val end = eyes.fma(eyes.distanceTo(box.center) + box.size * 3, rotation.viewVector)
        val hit = box.firstHit(eyes, end) ?: return false
        return throughWalls || hasLineOfSight(eyes, hit.fma(-1e-3, rotation.viewVector))
    }

    internal fun sizeFrom(eyes: Vec3): RotationDelta {
        if (box.contains(eyes)) {
            return RotationDelta(180f, 180f)
        }

        val center = Rotation.lookingAt(box.center, eyes)
        val corners = box.vertices.mapToArray { Rotation.lookingAt(it, eyes) }
        val height = corners.maxOf { it.pitch } - corners.minOf { it.pitch }
        if (eyes.x in box.minX..box.maxX && eyes.z in box.minZ..box.maxZ) {
            val pole = if (box.minY > eyes.y) corners.maxOf { it.pitch } + 90f else 90f - corners.minOf { it.pitch }
            return RotationDelta(360f, pole)
        }

        val yaws = corners.mapToFloatArray { angleDifference(it.yaw, center.yaw) }
        return RotationDelta(yaws.max() - yaws.min(), height)
    }

    @AddonApi
    companion object {

        @JvmStatic
        fun of(entity: Entity) = Surface(entity.boundingBox.inflate(entity.pickRadius.toDouble()))

    }

}
