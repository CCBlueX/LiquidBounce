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
import net.ccbluex.liquidbounce.utils.aiming.RotationManager
import net.ccbluex.liquidbounce.utils.entity.fallingPlayer
import net.ccbluex.liquidbounce.features.module.modules.combat.automace.ModuleAutoMace.Phase
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.inventory.InventoryPlan
import net.ccbluex.liquidbounce.utils.render.trajectory.TrajectoryInfo
import net.minecraft.client.player.LocalPlayer
import net.minecraft.world.level.ClipContext
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3

internal fun ModuleAutoMace.pearl(p: LocalPlayer): Int {
    return if (pearlBoost || highAltitude) availablePearl(p) else -1
}

private fun remainingAirTicks(p: LocalPlayer): Int =
    p.fallingPlayer(RotationManager.movementYaw).findCollision(36)?.let { it.tick + 1 } ?: 37

internal fun ModuleAutoMace.wantsAirPearl(p: LocalPlayer, gap: Double): Boolean {
    return gap > (if (spear(p) >= 0) 9 else 5) && pearl(p) >= 0 && charge(p) >= 0
}

context(plan: InventoryPlan)
internal suspend fun ModuleAutoMace.tryAirPearl(p: LocalPlayer, reach: Double): Boolean {
    val offset: Vec3 = checkNotNull(target).position().subtract(p.getEyePosition())
    val gap: Double = offset.horizontalDistance()
    if (
        gap <= reach ||
            p.getDeltaMovement().y > 0.95 ||
            p.getDeltaMovement().y < -0.35 ||
            !wantsAirPearl(p, gap) ||
            !p.hasLineOfSight(checkNotNull(target))
    ) {
        return false
    }
    val pearl: Int = pearl(p)

    val remaining: Int = remainingAirTicks(p)
    val vy: Double = p.getDeltaMovement().y
    if (
        vy > 0.06 &&
            !highAltitude &&
            remaining - Math.ceil((vy - 0.06) / LivingEntity.DEFAULT_BASE_GRAVITY) >= Math.max(21.0, Math.ceil(gap / 1.3) + 4)
    ) {
        return false
    }
    val inherited: Vec3 = movement(p)
    var lead: Vec3 =
        checkNotNull(target).position().subtract(checkNotNull(target).oldPosition()).scale(8.0)
    if (lead.length() > 2) lead = lead.normalize().scale(2.0)
    val plan = airborne(offset.add(lead), inherited, p.getDeltaMovement(), remaining)
    if (plan == null) return false
    releaseHand(p)
    return launchPearl(p, pearl, plan, inherited, Phase.AIR_PEARL)
}

context(plan: InventoryPlan)
internal suspend fun ModuleAutoMace.updateAirPearl(p: LocalPlayer): Boolean {
    val eye: Vec3 = p.getEyePosition()
    val elapsed: Int = p.tickCount - pearlAt
    if (eye.distanceToSqr(checkNotNull(lastAirEye)) > 16 && elapsed > 2) {
        peakY = p.getY()
        windImpactY = Double.POSITIVE_INFINITY
        chaseAtApex = false
        enter(Phase.TRACK)
        return true
    }
    lastAirEye = eye
    peakY = Math.max(peakY, p.getY())
    if (p.onGround() || !valid(target) || elapsed > checkNotNull(flight).tick + 5) {
        enter(Phase.RECOVER)
        return false
    }
    if (!airChargeThrown) {
        observePearl(p, elapsed)
        if (elapsed >= 2) {
            val slot: Int = charge(p, hotbarOnly = true)
            val shot =
                airShot(
                    checkNotNull(pearlVelocity),
                    checkNotNull(target).position().subtract(checkNotNull(pearlEye)),
                    elapsed,
                    eye.subtract(checkNotNull(pearlEye)),
                    movement(p),
                    elapsed + remainingAirTicks(p),
                    neuralProjectile,
                )
            if (
                slot >= 0 &&
                    shot != null &&
                    clear(
                        p,
                        eye,
                        checkNotNull(pearlEye).add(position(checkNotNull(pearlVelocity), shot.age)),
                    )
            ) {
                airChargeThrown = projectile(p, slot, Rotation.fromRotationVec(shot.direction))
            }
        }
    }
    protect(p)
    return true
}

context(plan: InventoryPlan)
internal suspend fun ModuleAutoMace.startPearl(p: LocalPlayer, slot: Int): Boolean {
    val eye: Vec3 = p.getEyePosition()
    val inherited: Vec3 = movement(p)
    var lead: Vec3 =
        checkNotNull(target).position().subtract(checkNotNull(target).oldPosition()).scale(8.0)
    if (lead.horizontalDistance() > 2) lead = lead.normalize().scale(2.0)
    var next: Vec3 = p.getDeltaMovement()
    if (p.onGround()) next = Vec3(next.x, 0.0, next.z)
    val offset: Vec3 = checkNotNull(target).position().add(lead).subtract(eye)
    val direct: Boolean = !highFlight && phase != Phase.BOOST
    val approach: Boolean = direct && offset.horizontalDistance() >= 30
    val plan: AutoMaceFlightPlan?
    if (highFlight) {
        plan =
            if (canJumpAgain(p)) {
                forCatch(offset, inherited)
            } else {
                choose(offset, inherited, next, p.onGround())
            }
    } else if (approach) {
        plan = approach(offset, inherited)
    } else {
        plan =
            when (phase) {
                Phase.HOP ->
                    quick(
                        offset,
                        inherited,
                        8,
                        Vec3(0.0, launchY - p.getY(), 0.0),
                        true,
                    )
                Phase.BOOST -> choose(offset, inherited, next, false)
                else ->
                    quick(
                        offset,
                        inherited,
                        3,
                        Vec3.ZERO,
                        canJumpAgain(p),
                        closeBoost,
                    )
            }
    }
    if (plan == null) return false
    directPearl = direct
    return launchPearl(
        p,
        slot,
        plan,
        inherited,
        if (approach) Phase.APPROACH else Phase.WIND_FOLLOW,
    )
}

context(_: InventoryPlan)
internal suspend fun ModuleAutoMace.launchPearl(
    p: LocalPlayer,
    slot: Int,
    plan: AutoMaceFlightPlan,
    inherited: Vec3,
    next: Phase,
): Boolean {
    val eye = p.eyePosition
    val direction = Rotation.fromRotationVec(plan.pearl).normalize()
    val initial = direction.directionVector.scale(TrajectoryInfo.GENERIC.initialVelocity).add(inherited)
    if (!canLaunchPearl(p, plan, eye, initial, next == Phase.STRIKE_PEARL)) return false
    if (!projectile(p, slot, direction)) return false
    pearlEye = eye
    pearlVelocity = initial
    pearlAt = p.tickCount
    observedPearl = null
    followJump = null
    airChargeThrown = false
    lastAirEye = eye
    flight = plan
    enter(next)
    return true
}

private fun ModuleAutoMace.canLaunchPearl(
    p: LocalPlayer,
    plan: AutoMaceFlightPlan,
    eye: Vec3,
    velocity: Vec3,
    strike: Boolean,
): Boolean {
    val destination = eye.add(plan.destination)
    var previous = eye.add(0.0, -0.1, 0.0)
    for (tick in 1..plan.tick) {
        val lastStrikeStep = strike && tick == plan.tick
        val point = if (lastStrikeStep) destination else eye.add(position(velocity, tick))
        if (!clear(p, previous, point)) return false
        if (!lastStrikeStep) previous = point
    }
    val bounds = p.boundingBox
    return if (strike) {
        p.level().noCollision(p, bounds.move(previous.subtract(p.position())))
    } else {
        clear(p, eye, destination) &&
            p.level().noCollision(p, bounds.move(destination.subtract(p.position())).inflate(0.4))
    }
}
