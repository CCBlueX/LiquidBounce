/*
 * This file is part of LiquidBounce (https://github.com/CCBlueX/LiquidBounce)
 *
 * Copyright (c) 2015 - 2026 CCBlueX
 *
 * LiquidBounce is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package net.ccbluex.liquidbounce.features.module.modules.combat.automace

import net.ccbluex.liquidbounce.features.module.modules.combat.automace.ModuleAutoMace.Phase
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.inventory.InventoryPlan
import net.minecraft.client.player.LocalPlayer
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl
import net.minecraft.world.level.ClipContext
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3

internal fun ModuleAutoMace.planHighCatch(
    p: LocalPlayer,
    elapsed: Int,
): AutoMaceFlightPlan.JumpShot? {
    if (!canJumpAgain(p) || observedPearl == null) return null
    if (p.onGround()) {
        return highCatch(
            checkNotNull(pearlVelocity),
            elapsed,
            p.getEyePosition().subtract(checkNotNull(pearlEye)),
        )
    }
    val feet: Vec3 = p.position()
    val floor =
        p.level()
            .clip(
                ClipContext(
                    feet,
                    feet.add(0.0, -16.0, 0.0),
                    ClipContext.Block.COLLIDER,
                    ClipContext.Fluid.ANY,
                    p,
                )
            )
    if (floor.getType() != HitResult.Type.BLOCK) return null
    val landing =
        landing(
            p.getEyePosition().subtract(checkNotNull(pearlEye)),
            p.getDeltaMovement(),
            feet.y - floor.getLocation().y,
            elapsed,
        )
    return if (landing == null) {
        null
    } else {
        highCatch(checkNotNull(pearlVelocity), landing.age, landing.eye)
    }
}

internal fun ModuleAutoMace.observePearl(p: LocalPlayer, elapsed: Int) {
    if (observedPearl != null || elapsed > 8) return
    for (e in (mc.level ?: return).entitiesForRendering()) {
        if (
            e is ThrownEnderpearl &&
                e.getOwner() === p &&
                e.tickCount <= 6 &&
                e.position().distanceToSqr(checkNotNull(pearlEye)) < 225
        ) {
            observedPearl = e

            pearlVelocity = initialVelocity(e.getDeltaMovement(), e.tickCount)
            pearlEye = e.position().subtract(position(checkNotNull(pearlVelocity), e.tickCount))
            break
        }
    }
}

context(_: InventoryPlan)
internal suspend fun ModuleAutoMace.updateFlight(p: LocalPlayer): Boolean {
    if (phase == Phase.BOOST) return performBoost(p)
    val elapsed = p.tickCount - pearlAt
    if (phase == Phase.WIND_FOLLOW && followPearl(p, elapsed)) return true
    return checkArrival(p, elapsed)
}

context(_: InventoryPlan)
private suspend fun ModuleAutoMace.performBoost(p: LocalPlayer): Boolean {
    peakY = maxOf(peakY, p.y)
    val enemy = target
    if (enemy == null || !valid(enemy) || !inRange(p, enemy, targetRange, true)) {
        enter(Phase.RECOVER)
        return false
    }
    val pearlSlot = pearl(p)
    if (pearlSlot >= 0 && movement(p).y > 0 && waitOrLaunchBoost(p, enemy.position(), pearlSlot))
        return true
    enter(Phase.TRACK)
    return false
}

context(_: InventoryPlan)
private suspend fun ModuleAutoMace.waitOrLaunchBoost(
    p: LocalPlayer,
    destination: Vec3,
    pearlSlot: Int,
): Boolean {
    val canHop = canJumpAgain(p)
    if (highFlight && canHop) {
        if (p.y - launchY < 2 || movement(p).y > 0.84) return true
        boostThrowAt = p.tickCount
    } else if (charge(p) < 0) {
        return true
    }
    if (boostThrowAt < 0) {
        val delay =
            boost(
                    destination.subtract(p.position()),
                    movement(p),
                    p.deltaMovement,
                    if (canHop) p.y - launchY else 0.0,
                    10,
                )
                ?.delay ?: 0
        boostThrowAt = p.tickCount + delay
    }
    return p.tickCount < boostThrowAt || startPearl(p, pearlSlot)
}

context(_: InventoryPlan)
private suspend fun ModuleAutoMace.followPearl(p: LocalPlayer, elapsed: Int): Boolean {
    observePearl(p, elapsed)
    val slot = charge(p)
    if (slot < 0 || elapsed <= 2 || !(if (highFlight) highAltitude else pearlBoost)) return false
    val eye = pearlEye ?: return false
    val velocity = pearlVelocity ?: return false
    val origin = p.eyePosition.subtract(eye)
    val ordinary = if (directPearl) null else intercept(velocity, elapsed, origin, movement(p))
    planFollowJump(p, elapsed, origin, ordinary)
    val jump = followJump
    val shot =
        if (jump != null && elapsed == jump.fireAt && validFollowJump(p, jump)) {
            followJump = null
            val age = jump.shot.age
            if (highFlight) {
                verticalEntry(velocity, age, elapsed, origin, movement(p))
            } else {
                entryAt(velocity, elapsed, origin, movement(p), age, age)
            }
        } else if (jump != null && waitForFollowJump(p, elapsed, jump)) {
            return true
        } else {
            followJump = null
            ordinary
        }
    if (shot != null) {
        if (waitForBetterShot(p, elapsed, origin, shot, velocity)) return true
        val impact = eye.add(position(velocity, shot.age))
        if (
            clear(p, p.eyePosition, impact) &&
                projectile(p, slot, Rotation.fromRotationVec(shot.direction))
        ) {
            enter(Phase.TELEPORT)
        }
    }
    return false
}

private fun ModuleAutoMace.planFollowJump(
    p: LocalPlayer,
    elapsed: Int,
    origin: Vec3,
    shot: AutoMaceFlightPlan.Intercept?,
) {
    if (highFlight && followJump == null && elapsed <= 12) {
        val jump = planHighCatch(p, elapsed)
        if (jump != null && (shot == null || jump.shot.error < shot.error)) followJump = jump
    }
    val enemy = target ?: return
    val plan = flight ?: return
    val observed = observedPearl != null || elapsed >= 5
    if (!directPearl || !valid(enemy) || !p.onGround() || elapsed >= plan.tick || !observed) return
    val canHop = canJumpAgain(p)
    if (!canHop || followJump == null) {
        val offset = enemy.position().subtract(checkNotNull(pearlEye))
        followJump =
            quickShot(
                checkNotNull(pearlVelocity),
                offset,
                elapsed,
                origin,
                if (canHop) null else movement(p),
                closeBoost,
            )
    }
}

private fun ModuleAutoMace.validFollowJump(p: LocalPlayer, jump: AutoMaceFlightPlan.JumpShot) =
    valid(target) && (jump.jumpAt < 0 || canJumpAgain(p))

private fun ModuleAutoMace.waitForFollowJump(
    p: LocalPlayer,
    elapsed: Int,
    jump: AutoMaceFlightPlan.JumpShot,
): Boolean {
    if (!validFollowJump(p, jump)) return false
    if (elapsed < jump.jumpAt || jump.jumpAt < 0 && elapsed < jump.fireAt) return true
    if (elapsed == jump.jumpAt && p.onGround()) {
        jumpAt = p.tickCount + 1
        return true
    }
    return elapsed < jump.fireAt && p.deltaMovement.y > 0
}

private fun ModuleAutoMace.waitForBetterShot(
    p: LocalPlayer,
    elapsed: Int,
    origin: Vec3,
    shot: AutoMaceFlightPlan.Intercept,
    velocity: Vec3,
): Boolean {
    if (directPearl || kotlin.math.abs(shot.age - checkNotNull(flight).tick) > 2) return false
    var next = p.deltaMovement
    var futureOrigin = origin
    val onGround = p.onGround()
    for (later in 1..4) {
        if (onGround) next = Vec3(next.x, 0.0, next.z)
        futureOrigin = futureOrigin.add(next)
        val future = intercept(velocity, elapsed + later, futureOrigin, next)
        if (future != null && future.error < shot.error) return true
        next = nextMotion(next, onGround)
    }
    return false
}

private fun ModuleAutoMace.checkArrival(p: LocalPlayer, elapsed: Int): Boolean {
    val height = if (directPearl) launchY + 4 else checkNotNull(pearlEye).y + 10
    if (p.y > height && elapsed > 4) {
        windImpactY = Double.POSITIVE_INFINITY
        peakY = p.y
        chaseAtApex = false
        enter(Phase.TRACK)
        return true
    }
    val end = checkNotNull(flight).tick
    val timeout = maxOf(end + 20, apex(checkNotNull(pearlVelocity).y) * 2 + 24)
    if (elapsed > end + 9 && (observedPearl?.isRemoved == true || elapsed > timeout)) {
        enter(Phase.RECOVER)
        return false
    }
    return true
}
