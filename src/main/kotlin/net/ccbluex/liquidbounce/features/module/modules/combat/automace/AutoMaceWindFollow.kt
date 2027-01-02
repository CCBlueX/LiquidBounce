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

import net.ccbluex.liquidbounce.utils.entity.PlayerSimulationCache
import net.ccbluex.liquidbounce.features.module.modules.combat.automace.ModuleAutoMace.Phase
import net.ccbluex.liquidbounce.features.module.modules.combat.automace.ModuleAutoMace.Prediction
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.inventory.InventoryPlan
import net.minecraft.client.player.LocalPlayer
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl
import net.minecraft.world.phys.Vec3
import kotlin.math.abs

internal val ModuleAutoMace.neuralProjectile: Boolean
    get() = projectilePrediction == Prediction.NEURAL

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
    if (pearlSlot >= 0 && movement(p).y > 0 && waitOrLaunchBoost(p, enemy.position(), pearlSlot)) {
        return true
    }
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
    return p.tickCount < boostThrowAt || startPearl(p, pearlSlot) || isAimingProjectile
}

context(_: InventoryPlan)
private suspend fun ModuleAutoMace.followPearl(p: LocalPlayer, elapsed: Int): Boolean {
    observePearl(p, elapsed)
    val slot = charge(p, hotbarOnly = true)
    if (slot < 0 || elapsed <= 2 || !(if (highFlight) highAltitude else pearlBoost)) return false
    val eye = checkNotNull(pearlEye)
    val velocity = checkNotNull(pearlVelocity)
    val origin = p.eyePosition.subtract(eye)
    val ordinary = if (directPearl) null else intercept(velocity, elapsed, origin, movement(p), neuralProjectile)
    planFollowJump(p, elapsed, origin, ordinary)
    val jump = followJump?.takeIf { elapsed < it.shot.age - 1 && validFollowJump(p, it) }
    followJump = jump
    if (jump != null && elapsed < jump.fireAt) {
        aim(Rotation.fromRotationVec(jump.shot.direction))
        return waitForFollowJump(p, elapsed, jump)
    }
    val shot = jump?.let { jumpIntercept(p, elapsed, origin, velocity, it.shot.age) } ?: ordinary
    if (shot != null && launchFollowCharge(p, elapsed, slot, eye, velocity, shot)) {
        if (phase == Phase.TELEPORT) followJump = null
        return true
    }
    return false
}

context(_: InventoryPlan)
private suspend fun ModuleAutoMace.launchFollowCharge(
    p: LocalPlayer,
    elapsed: Int,
    slot: Int,
    eye: Vec3,
    velocity: Vec3,
    shot: AutoMaceFlightPlan.Intercept,
): Boolean {
    if (waitForBetterShot(p, elapsed, p.eyePosition.subtract(eye), shot, velocity)) return true
    val impact = eye.add(position(velocity, shot.age))
    if (clear(p, p.eyePosition, impact) && projectile(p, slot, Rotation.fromRotationVec(shot.direction))) {
        enter(Phase.TELEPORT)
        return true
    }
    return false
}

private fun ModuleAutoMace.waitForBetterShot(
    p: LocalPlayer,
    elapsed: Int,
    origin: Vec3,
    shot: AutoMaceFlightPlan.Intercept,
    velocity: Vec3,
): Boolean {
    if (directPearl || abs(shot.age - checkNotNull(flight).tick) > 2) return false
    val forecast = PlayerSimulationCache.getSimulationForLocalPlayer()
    return (1..4).any { later ->
        val frame = forecast.getSnapshotAt(later + 1)
        val previous = forecast.getSnapshotAt(later)
        val futureOrigin = origin.add(frame.pos.subtract(p.position()))
        val inherited = frame.pos.subtract(previous.pos)
        val future = intercept(velocity, elapsed + later, futureOrigin, inherited, neuralProjectile)
        future != null && future.error < shot.error
    }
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
