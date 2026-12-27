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
package net.ccbluex.liquidbounce.features.module.modules.combat.pearlcatch

import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.entity.ping
import net.ccbluex.liquidbounce.utils.entity.throwMomentum
import net.ccbluex.liquidbounce.utils.render.trajectory.TrajectoryInfo
import net.minecraft.SharedConstants
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction.Axis
import net.minecraft.tags.FluidTags
import net.minecraft.world.entity.player.Player
import net.minecraft.world.entity.projectile.Projectile
import net.minecraft.world.entity.projectile.ProjectileUtil
import net.minecraft.world.entity.projectile.hurtingprojectile.windcharge.WindCharge
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl
import net.minecraft.world.level.ClipContext
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

internal data class AutoPearlCatchIntercept(val rotation: Rotation, val ticks: Int)

private val spreadDirections = arrayOf(
    Vec3(1.0, 0.0, 0.0), Vec3(-1.0, 0.0, 0.0),
    Vec3(0.0, 1.0, 0.0), Vec3(0.0, -1.0, 0.0),
    Vec3(0.0, 0.0, 1.0), Vec3(0.0, 0.0, -1.0),
)

internal fun findAutoPearlCatchIntercept(player: Player, pearl: ThrownEnderpearl): AutoPearlCatchIntercept? {
    val level = pearl.level()
    val origin = player.eyePosition
    val momentum = player.throwMomentum
    val wind = WindCharge(player, level, 0.0, 0.0, 0.0)
    val windBox = wind.boundingBox.inflate(ProjectileUtil.computeMargin(pearl).toDouble())
    val pearlPhysics = TrajectoryInfo.GENERIC
    val pearlLead = 2 + (player.ping.toDouble() / SharedConstants.MILLIS_PER_TICK).roundToInt().coerceIn(0, 12)
    var start = pearl.position()
    var velocity = pearl.deltaMovement

    for (steps in -pearlLead..36) {
        val water = level.getFluidState(BlockPos.containing(start)).`is`(FluidTags.WATER)
        val drag = if (water) pearlPhysics.dragInWater else pearlPhysics.drag
        velocity = velocity.add(0.0, -pearl.gravity, 0.0).scale(drag.toFloat().toDouble())
        val end = start.add(velocity)
        if (velocity.y <= 0.0 || !pearl.canTravel(start, end)) {
            break
        }
        if (steps > 0 && end.y > origin.y + 4.0) {
            val base = origin.add(momentum.scale(steps.toDouble()))
            val reach = TrajectoryInfo.WIND_CHARGE.initialVelocity * steps
            val direction = interceptDirection(start, end, base, windBox, reach)
            if (direction != null && wind.canTravel(origin, base.add(direction.scale(reach)))) {
                return AutoPearlCatchIntercept(Rotation.fromRotationVec(direction), steps + 1)
            }
        }
        start = end
    }
    return null
}

private fun Projectile.canTravel(start: Vec3, end: Vec3): Boolean =
    level().clip(ClipContext(start, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this))
        .type == HitResult.Type.MISS

private fun interceptDirection(start: Vec3, end: Vec3, base: Vec3, box: AABB, reach: Double): Vec3? {
    val delta = end.subtract(start)
    val midpoint = start.lerp(end, 0.5).subtract(base)
    if (abs(midpoint.distanceTo(box.center) - reach) > delta.length() + box.size) {
        return null
    }
    val spread = reach * 0.0172275
    var best: Vec3? = null
    var bestScore = 2
    for (axis in Axis.entries) {
        if (abs(delta.get(axis)) < 1e-5) {
            continue
        }
        val face = if (delta.get(axis) > 0.0) box.min(axis) else box.max(axis)
        for (fraction in listOf(0.5, 0.25, 0.75)) {
            val crossing = start.lerp(end, fraction).subtract(base)
            val axial = crossing.get(axis) - face
            if (abs(axial) >= reach) {
                continue
            }
            val radial = crossing.subtract(box.center).with(axis, 0.0).normalize()
            val offset = radial.scale(sqrt(reach * reach - axial * axial)).with(axis, axial)
            val moved = box.move(base.add(offset))
            val score = spreadDirections.count { moved.move(it.scale(spread * 0.5)).clip(start, end).isPresent }
            if (score > bestScore && moved.clip(start, end).isPresent) {
                best = offset.scale(1.0 / reach)
                bestScore = score
            }
        }
    }
    return best
}
