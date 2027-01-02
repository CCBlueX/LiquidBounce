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

import net.ccbluex.liquidbounce.utils.inventory.InventoryManager
import net.ccbluex.liquidbounce.features.module.modules.combat.automace.ModuleAutoMace.Phase
import net.ccbluex.liquidbounce.utils.aiming.RotationManager
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.inventory.InventoryPlan
import net.minecraft.client.player.LocalPlayer
import net.minecraft.world.entity.LivingEntity

context(_: InventoryPlan)
internal suspend fun ModuleAutoMace.findStartTarget(p: LocalPlayer): Boolean {
    if (tryOpeningPearl(p) || isAimingProjectile) return false
    val canChase = spear(p) >= 0 || wings(p) >= 0
    val onGround = p.onGround()
    val ready = if (onGround) charge(p) >= 0 && hasLaunchSpace(p, 4.0) else canChase
    if (!ready) return false
    val radius = if (canChase || pearl(p) >= 0) maxOf(targetRange, range) else range
    target = targetSelector.targets().firstOrNull { enemy ->
        inRange(p, enemy, radius, !onGround) && p.hasLineOfSight(enemy)
    }
    if (target == null) return false
    return if (onGround) {
        enter(Phase.AIM)
        true
    } else {
        enterAirChase(p)
    }
}

context(_: InventoryPlan)
private suspend fun ModuleAutoMace.enterAirChase(p: LocalPlayer): Boolean {
    val slot = weapon(p)
    if (slot < 0 || mace(p, hotbarOnly = true) < 0) return false
    equip(p, slot)
    peakY = p.y + p.fallDistance
    enter(Phase.TRACK)
    return true
}

context(_: InventoryPlan)
private suspend fun ModuleAutoMace.tryOpeningPearl(p: LocalPlayer): Boolean {
    if (!airPearlStrike || availablePearl(p) < 0 || mace(p) < 0) return false
    val enemy = targetSelector.targets().firstOrNull { elevated(p, it) && p.hasLineOfSight(it) }
    if (enemy == null) return false
    if (p.onGround()) {
        if (!stageMace(p) || InventoryManager.isInventoryOpen) return true
        stageWindCharges(p)
    }
    if (InventoryManager.isInventoryOpen) return true
    return throwAtTarget(p, enemy)
}

context(_: InventoryPlan)
internal suspend fun ModuleAutoMace.prepareLaunch(p: LocalPlayer) {
    val pearlSlot = pearl(p)
    val glider = wings(p) >= 0
    val spear = spear(p) >= 0
    val enemy = target
    val radius = if (spear || pearlSlot >= 0 || glider) maxOf(range, targetRange) else range
    val hasGear = charge(p) >= 0 && mace(p) >= 0
    if (
        !hasGear || !p.onGround() || ticks > 60 || enemy == null || !visibleInRange(p, enemy, radius)
    ) {
        reset(p)
        return
    }
    if (!stageMace(p) || InventoryManager.isInventoryOpen) return
    stageAxe(p)
    if (InventoryManager.isInventoryOpen) return
    stageWindCharges(p)
    if (InventoryManager.isInventoryOpen) return
    val weaponSlot = weapon(p)
    if (weaponSlot < 0) return
    planLaunch(p, enemy, weaponSlot, pearlSlot, glider, spear)
}

context(_: InventoryPlan)
private suspend fun ModuleAutoMace.planLaunch(
    p: LocalPlayer,
    enemy: LivingEntity,
    weaponSlot: Int,
    pearlSlot: Int,
    glider: Boolean,
    spear: Boolean,
) {
    launchY = p.y
    val offset = enemy.position().subtract(p.position())
    val gap = offset.horizontalDistance()
    val inReach = inRange(p, enemy, range, false)
    val closing =
        autoMove &&
            gap < 7 &&
            offset.subtract(movement(p).scale(14.0)).horizontalDistance() <=
                p.entityInteractionRange()
    highFlight = pearlSlot >= 0 && highAltitude
    closeBoost =
        !highFlight && pearlSlot >= 0 && inRange(p, enemy, p.entityInteractionRange(), false)
    val canCloseWithoutPearl = glider || inReach || closing || spear && gap <= 8
    val skipPearl = !highFlight && !closeBoost && canCloseWithoutPearl
    if (preparePearlLaunch(p, if (skipPearl) -1 else pearlSlot, weaponSlot, gap)) return
    val hasAlternative = closing || boostPending || glider || spear || inReach
    if (!hasAlternative) {
        reset(p)
        return
    }
    val waitForGlide = glider && !boostPending && autoMove && gap > 6 && ticks < 3
    if (waitForGlide && movement(p).horizontalDistance() < 0.15) return
    prepareLaunchWings(p, glider, gap)
    launchWindCharge(p, weaponSlot)
}

context(_: InventoryPlan)
private suspend fun ModuleAutoMace.preparePearlLaunch(
    p: LocalPlayer,
    slot: Int,
    weaponSlot: Int,
    gap: Double,
): Boolean {
    boostPending = slot >= 0 && chargeCount(p) >= 2 && hasLaunchSpace(p, 30.0)
    val canThrow = slot >= 0 && (!highFlight || !boostPending && hasLaunchSpace(p, 16.0))
    if (!canThrow) return false
    if (heldSlot < 0) equip(p, weaponSlot)
    val currentSlot = pearl(p)
    if (currentSlot >= 0 && (startPearl(p, currentSlot) || isAimingProjectile)) return true
    if (closeBoost) {
        closeBoost = false
        boostPending = false
    } else if (!highFlight && gap > 40 && canJumpAgain(p)) {
        jumpAt = p.tickCount + 1
        enter(Phase.HOP)
        return true
    }
    return false
}

context(_: InventoryPlan)
private suspend fun ModuleAutoMace.launchWindCharge(p: LocalPlayer, weaponSlot: Int) {
    if (InventoryManager.isInventoryOpen) return
    val down = Rotation(p.yRot, 90.0f).normalize()
    if (!aimProjectile(down)) return
    if (heldSlot < 0) equip(p, weaponSlot)
    if (InventoryManager.isInventoryOpen) return
    val slot = charge(p, hotbarOnly = true)
    if (slot < 0 || !useProjectile(p, slot, RotationManager.actualServerRotation)) {
        reset(p)
        return
    }
    windLaunchTick = p.tickCount
    jumpAt = p.tickCount + 1
    enter(Phase.LAUNCH)
}

context(_: InventoryPlan)
internal suspend fun ModuleAutoMace.tickHop(p: LocalPlayer) {
    val enemy = target
    val hasGear = pearl(p) >= 0 && weapon(p) >= 0 && charge(p) >= 0 && mace(p) >= 0
    val hasTarget = enemy != null && valid(enemy) && p.hasLineOfSight(enemy)
    if (!hasTarget || !hasGear || ticks > 7 || !canJumpAgain(p)) {
        reset(p)
        return
    }
    val verticalSpeed = movement(p).y
    if (!p.onGround() && verticalSpeed > 0 && verticalSpeed <= 0.17) {
        if (heldSlot < 0) equip(p, weapon(p))
        val slot = pearl(p)
        if (slot < 0 || !startPearl(p, slot) && !isAimingProjectile) reset(p)
    }
}

internal fun ModuleAutoMace.waitForApproach(p: LocalPlayer) {
    val plan = checkNotNull(flight)
    val arrived = p.onGround() && arrived(p.eyePosition, checkNotNull(pearlEye), plan.destination)
    if (arrived || ticks > plan.tick + 20) reset(p)
}

private fun ModuleAutoMace.visibleInRange(p: LocalPlayer, enemy: LivingEntity, radius: Double) =
    valid(enemy) && p.hasLineOfSight(enemy) && inRange(p, enemy, radius, false)

private fun hasLaunchSpace(p: LocalPlayer, height: Double) =
    p.level().noCollision(p, p.boundingBox.expandTowards(0.0, height, 0.0))
