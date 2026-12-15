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
import net.ccbluex.liquidbounce.utils.aiming.aim.AimGoal
import net.ccbluex.liquidbounce.utils.aiming.utils.RotationUtil.angleDifference
import net.ccbluex.liquidbounce.utils.client.world
import net.ccbluex.liquidbounce.utils.math.centerOnSide
import net.ccbluex.liquidbounce.utils.math.fma
import net.ccbluex.liquidbounce.utils.raytracing.hasLineOfSight
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.entity.Entity
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.Vec3
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

internal class SurfaceInspection(
    val description: String,
    val miss: String?,
    val landing: Vec3,
    val aimed: Vec3,
)

@AddonApi
open class Surface @JvmOverloads constructor(
    val box: AABB,
    val face: Direction? = null,
    val throughWalls: Boolean = false,
    val reach: Double = Double.MAX_VALUE,
) {

    open fun isHitBy(eyes: Vec3, rotation: Rotation): Boolean {
        if (box.contains(eyes)) {
            return face == null
        }

        val direction = rotation.viewVector
        val hit = clip(eyes, rotation, min(reach, clipLength(eyes))) ?: return false
        if (face != null && hit.direction != face) {
            return false
        }
        return throughWalls || hasLineOfSight(eyes, hit.location.fma(-1e-3, direction))
    }

    internal open fun inspect(eyes: Vec3, view: Rotation, goal: Rotation): SurfaceInspection {
        val isOutside = !box.contains(eyes)
        val hit = if (isOutside) clip(eyes, view, clipLength(eyes)) else null
        val miss = when {
            !isOutside -> "eyes inside the box".takeIf { face != null }
            hit == null -> "beside the surface"
            eyes.distanceTo(hit.location) > reach ->
                "out of reach, %.2f of %.2f blocks".format(Locale.ROOT, eyes.distanceTo(hit.location), reach)
            face != null && hit.direction != face -> "on face ${hit.direction}, not $face"
            !throughWalls && !hasLineOfSight(eyes, hit.location.fma(-1e-3, view.viewVector)) -> "behind a wall"
            else -> null
        }
        val aimed = (if (isOutside) clip(eyes, goal, clipLength(eyes))?.location else null)
            ?: eyes.fma(max(eyes.distanceTo(box.center), 1.0), goal.viewVector)
        val landing = hit?.location ?: eyes.fma(eyes.distanceTo(aimed), view.viewVector)
        return SurfaceInspection(describe("box"), miss, landing, aimed)
    }

    protected fun describe(kind: String) = buildString {
        append(kind)
        face?.let { append(", face ").append(it) }
        if (reach < Double.MAX_VALUE) {
            append(", reach %.2f".format(Locale.ROOT, reach))
        }
        append(if (throughWalls) ", through walls" else ", line of sight")
    }

    internal fun aimGoal(
        goal: Rotation,
        eyes: Vec3,
        reached: Boolean,
        kind: AimGoal.Kind,
        entity: Entity?,
    ): AimGoal {
        if (box.contains(eyes)) {
            return AimGoal(goal, 180f, 180f, reached, kind, entity = entity)
        }

        val corners = corners
        val center = Rotation.lookingAt(face?.let(box::centerOnSide) ?: box.center, eyes)
        var minYaw = Float.POSITIVE_INFINITY
        var maxYaw = Float.NEGATIVE_INFINITY
        var minPitch = Float.POSITIVE_INFINITY
        var maxPitch = Float.NEGATIVE_INFINITY
        for (corner in corners) {
            val rotation = Rotation.lookingAt(corner, eyes)
            val yaw = angleDifference(rotation.yaw, center.yaw)
            minYaw = min(minYaw, yaw)
            maxYaw = max(maxYaw, yaw)
            minPitch = min(minPitch, rotation.pitch)
            maxPitch = max(maxPitch, rotation.pitch)
        }
        val distance = sqrt(box.distanceToSqr(eyes)).toFloat()
        val isOverEyes = eyes.x in corners.minOf { it.x }..corners.maxOf { it.x } &&
            eyes.z in corners.minOf { it.z }..corners.maxOf { it.z }
        if (isOverEyes) {
            val height = if (corners[0].y < eyes.y) 90f - minPitch else maxPitch + 90f
            return AimGoal(goal, 360f, height, reached, kind, distance, entity)
        }
        return AimGoal(goal, maxYaw - minYaw, maxPitch - minPitch, reached, kind, distance, entity)
    }

    private fun clipLength(eyes: Vec3) = eyes.distanceTo(box.center) + box.xsize + box.ysize + box.zsize

    private fun clip(eyes: Vec3, rotation: Rotation, length: Double): BlockHitResult? =
        AABB.clip(listOf(box), eyes, eyes.fma(length, rotation.viewVector), BlockPos.ZERO)

    val corners: List<Vec3>
        get() = buildList {
            for (x in sides(Direction.Axis.X, box.minX, box.maxX)) {
                for (y in sides(Direction.Axis.Y, box.minY, box.maxY)) {
                    for (z in sides(Direction.Axis.Z, box.minZ, box.maxZ)) {
                        add(Vec3(x, y, z))
                    }
                }
            }
        }

    private fun sides(axis: Direction.Axis, min: Double, max: Double) = when {
        face?.axis != axis -> doubleArrayOf(min, max)
        face.axisDirection == Direction.AxisDirection.POSITIVE -> doubleArrayOf(max)
        else -> doubleArrayOf(min)
    }

    @AddonApi
    companion object {

        @JvmStatic
        @JvmOverloads
        fun of(entity: Entity, throughWalls: Boolean = false) =
            Surface(entity.boundingBox.inflate(entity.pickRadius.toDouble()), throughWalls = throughWalls)

        @JvmStatic
        @JvmOverloads
        fun of(pos: BlockPos, face: Direction? = null, throughWalls: Boolean = false): Surface {
            val shape = world.getBlockState(pos).getShape(world, pos)
            val box = if (shape.isEmpty) AABB(pos) else shape.bounds().move(pos)
            return Surface(box, face, throughWalls)
        }

    }

}
