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

import net.ccbluex.liquidbounce.features.addon.AddonApi
import net.ccbluex.liquidbounce.utils.math.firstHit
import net.ccbluex.liquidbounce.utils.math.fma
import net.ccbluex.liquidbounce.utils.raytracing.hasLineOfSight
import net.minecraft.util.Mth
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

        val hit = firstHit(eyes, rotation) ?: return false
        return throughWalls || hasLineOfSight(eyes, hit.fma(-1e-3, rotation.viewVector))
    }

    internal open fun sizeAround(rotation: Rotation, eyes: Vec3): RotationDelta {
        if (box.contains(eyes)) {
            return RotationDelta(180f, 180f)
        }

        return RotationDelta(
            sizeAround(eyes, 180f) { rotation.add(x = 0f, y = it) },
            sizeAround(eyes, 90f) { rotation.add(x = it, y = 0f) },
        )
    }

    private inline fun sizeAround(eyes: Vec3, limit: Float, crossinline turnedBy: (Float) -> Rotation): Float {
        val step = limit / 1024
        val missed = Mth.binarySearch(1, 1024) {
            firstHit(eyes, turnedBy(it * step)) == null || firstHit(eyes, turnedBy(-it * step)) == null
        }
        return (missed - 1) * step * 2
    }

    private fun firstHit(eyes: Vec3, rotation: Rotation): Vec3? =
        box.firstHit(eyes, eyes.fma(eyes.distanceTo(box.center) + box.size * 3, rotation.viewVector))

    @AddonApi
    companion object {

        @JvmStatic
        fun of(entity: Entity) = Surface(entity.boundingBox.inflate(entity.pickRadius.toDouble()))

    }

}
