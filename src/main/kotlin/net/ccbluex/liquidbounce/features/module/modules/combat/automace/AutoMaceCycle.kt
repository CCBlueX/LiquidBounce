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
import kotlin.math.ceil
import net.minecraft.SharedConstants
import net.ccbluex.liquidbounce.utils.entity.ping
import net.ccbluex.liquidbounce.features.module.modules.combat.automace.ModuleAutoMace.Phase
import net.ccbluex.liquidbounce.utils.inventory.InventoryPlan
import net.minecraft.client.player.LocalPlayer
import net.minecraft.world.item.Items

context(_: InventoryPlan)
internal suspend fun ModuleAutoMace.tick() {
    val p = mc.player
    if (p == null || !canContinue(p)) {
        reset(p)
        return
    }
    if (InventoryManager.isInventoryOpen) return
    ticks++
    isAimingProjectile = false
    isAimingClutch = false
    if (updatePreparation(p)) return
    updateWindImpact(p)
    if (updateApproach(p) || landedOrTimedOut(p)) return

    if (phase == Phase.HIT || phase == Phase.LAND) advanceAfterHit(p)
    peakY = maxOf(peakY, p.y)
    retargetAfterBurst(p)
    if (phase == Phase.TRACK && trackTarget(p)) return
    if (phase == Phase.RECOVER || !p.onGround() && waitingForBurst(p)) protect(p)
}

private fun ModuleAutoMace.canContinue(p: LocalPlayer): Boolean {
    val active = mc.gameMode != null && p.isAlive && !p.isSpectator && !p.isPassenger
    val flying = p.abilities.flying || (p.isFallFlying && phase != Phase.GLIDE)
    val free = p.containerMenu === p.inventoryMenu && mc.gui.screen() == null && !p.isUsingItem
    return active && !flying && !p.isInWater && !p.isInLava && free && hasExpectedHand(p)
}

private fun ModuleAutoMace.hasExpectedHand(p: LocalPlayer): Boolean {
    val selected = if (chargeSlot >= 0) chargeSlot else heldSlot
    if (heldSlot >= 0 && p.inventory.selectedSlot != selected) return false
    return chargeSlot < 0 ||
        phase == Phase.SHIELD_SMASH ||
        p.mainHandItem.isEmpty ||
        fastItem(p.mainHandItem)
}

context(_: InventoryPlan)
private suspend fun ModuleAutoMace.updatePreparation(p: LocalPlayer): Boolean {
    if (phase == Phase.GLIDE_PREPARE) return finishGlidePreparation(p)
    if (phase == Phase.GLIDE) {
        val gliding = continueGlide(p)
        if (gliding) return true
        if (!restoreChest(p)) {
            if (p.onGround()) reset(p)
            return true
        }
        enter(Phase.TRACK)
        return false
    }
    if (phase == Phase.READY && !findStartTarget(p)) return true
    when (phase) {
        Phase.STRIKE_PEARL -> finishPearlStrike(p)
        Phase.SHIELD_SMASH -> finishShieldSmash(p)
        Phase.AIM -> prepareLaunch(p)
        Phase.HOP -> tickHop(p)
        Phase.APPROACH -> waitForApproach(p)
        else -> return false
    }
    return true
}

context(_: InventoryPlan)
private suspend fun ModuleAutoMace.finishGlidePreparation(p: LocalPlayer): Boolean {
    val enemy = target
    peakY = maxOf(peakY, p.y)
    if (enemy != null && canOpenWings(p, enemy)) return true
    if (!restoreChest(p)) {
        if (p.onGround()) reset(p)
        return true
    }
    enter(Phase.TRACK)
    return false
}

context(_: InventoryPlan)
private suspend fun ModuleAutoMace.finishShieldSmash(p: LocalPlayer) {
    val canHit =
        shieldSmash &&
            valid(target) &&
            p.mainHandItem.item == Items.MACE &&
            canStrike(p, p.entityInteractionRange())
    if (canHit && attackMace(p, chargeSlot)) return
    releaseHand(p)
    enter(Phase.RECOVER)
    if (p.onGround()) reset(p) else protect(p)
}

private fun ModuleAutoMace.updateWindImpact(p: LocalPlayer) {
    if (
        windLaunchTick >= 0 &&
            p.tickCount - windLaunchTick <= 6 &&
            p.deltaMovement.y > 0.45 &&
            p.y < launchY + 3
    ) {
        windImpactY = p.y
        windLaunchTick = -1
    }
}

context(_: InventoryPlan)
private suspend fun ModuleAutoMace.updateApproach(p: LocalPlayer): Boolean {
    if (phase == Phase.LAUNCH) {
        if (p.onGround()) {
            if (ticks > 6) reset(p)
            return true
        }
        peakY = p.y
        chaseAtApex = true
        enter(if (boostPending) Phase.BOOST else Phase.TRACK)
    }
    return when (phase) {
        Phase.BOOST,
        Phase.WIND_FOLLOW,
        Phase.TELEPORT -> updateFlight(p)
        Phase.AIR_PEARL -> updateAirPearl(p)
        else -> false
    }
}

private fun ModuleAutoMace.landedOrTimedOut(p: LocalPlayer): Boolean {
    val pendingBurst = waitingForBurst(p)
    if (p.onGround() && pendingBurst && p.deltaMovement.y <= 0.1) return true
    val finished = (p.onGround() && !pendingBurst) || ticks > 100
    if (finished) reset(p)
    return finished
}

private fun ModuleAutoMace.waitingForBurst(p: LocalPlayer): Boolean =
    burstHit && chain && (phase == Phase.HIT || phase == Phase.LAND) &&
        ticks <= 4 + ceil(p.ping / SharedConstants.MILLIS_PER_TICK.toDouble()).toInt().coerceIn(0, 20)

private fun ModuleAutoMace.advanceAfterHit(p: LocalPlayer) {
    if (p.deltaMovement.y > 0.1) {
        windImpactY = Double.POSITIVE_INFINITY
        peakY = p.y
        chaseAtApex = true
        rebound = burstHit && chain
        glideUsed = false
        if (rebound) selectNextTarget(p)
        enter(if (rebound && target != null) Phase.TRACK else Phase.RECOVER)
    } else if (phase == Phase.HIT && ticks >= 3 && !waitingForBurst(p)) {
        val enemy = target
        val damaged = enemy != null && enemy.health + enemy.absorptionAmount < healthBeforeHit
        enter(if (damaged) Phase.LAND else Phase.RECOVER)
    }
}

private fun ModuleAutoMace.retargetAfterBurst(p: LocalPlayer) {
    if (!rebound || protectedFall || !chain || phase != Phase.TRACK && phase != Phase.RECOVER) {
        return
    }
    val enemy = target
    if (
        enemy != null &&
            valid(enemy) &&
            inRange(p, enemy, targetRange, true) &&
            p.hasLineOfSight(enemy)
    ) {
        return
    }
    selectNextTarget(p)
    if (target != null && phase == Phase.RECOVER) enter(Phase.TRACK)
}
