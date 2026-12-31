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
import net.ccbluex.liquidbounce.utils.block.SwingMode
import net.ccbluex.liquidbounce.utils.combat.attackEntity
import net.ccbluex.liquidbounce.utils.inventory.InventoryPlan
import net.ccbluex.liquidbounce.utils.item.attackSpeed
import net.ccbluex.liquidbounce.utils.item.getEnchantment
import net.minecraft.client.player.LocalPlayer
import net.minecraft.tags.ItemTags
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.item.enchantment.Enchantments
import net.minecraft.world.phys.Vec3

context(_: InventoryPlan)
internal suspend fun ModuleAutoMace.trackTarget(p: LocalPlayer): Boolean {
    val enemy = target
    if (
        enemy == null ||
            !valid(enemy) ||
            enemy.position().subtract(p.position()).horizontalDistance() > targetRange
    ) {
        releaseHand(p)
        enter(Phase.RECOVER)
        return false
    }
    val reach = p.entityInteractionRange()
    if (airPearlStrike && elevated(p, enemy) && (throwAtTarget(p, enemy) || isAimingProjectile)) return true
    if (prepareGlide(p, reach)) return true
    if (chestSource >= 0 && p.deltaMovement.y <= 0) restoreChest(p)
    aimForStrike(p, reach)

    val fall = minOf(p.fallDistance, peakY - p.y)
    if (p.deltaMovement.y <= 0.12) chaseAtApex = false
    val canHit = p.deltaMovement.y < 0 && fall > 1.5 && canStrike(p, reach)
    if (!canHit && pursueOrRecover(p, reach)) return true
    return finishTracking(p, enemy, reach, fall, canHit)
}

context(_: InventoryPlan)
private suspend fun ModuleAutoMace.pursueOrRecover(p: LocalPlayer, reach: Double): Boolean {
    if (rebound && chain && (tryAirPearl(p, reach) || isAimingProjectile)) return true
    if (!canStillSmash(p, reach)) protect(p)
    return protectedFall || isAimingClutch || tryLunge(p, reach)
}

context(_: InventoryPlan)
private suspend fun ModuleAutoMace.finishTracking(
    p: LocalPlayer,
    enemy: LivingEntity,
    reach: Double,
    fall: Double,
    canHit: Boolean,
): Boolean {
    val slot = if (autoSwap) prepareMace(p, fall) else heldSlot
    val blocking = enemy.isBlocking && enemy.useItem.item == Items.SHIELD
    val axe =
        if (shieldSmash && blocking && slot >= 0 && p.inventory.getItem(slot).item == Items.MACE) {
            prepareAxe(p, slot)
        } else {
            -1
        }
    val ready = canHit && !p.onGround()
    if (axe >= 0) {
        if (trackShield(p, axe, slot, reach, ready)) return true
    } else {
        prepareSmashHand(p, reach, p.getAttackStrengthScale(0.5f))
        if (ready && attackMace(p, slot)) return true
    }
    if (p.deltaMovement.y < 0 && p.y < enemy.y + 1.5 && !p.hasLineOfSight(enemy)) {
        enter(Phase.RECOVER)
    }
    return false
}

context(_: InventoryPlan)
private suspend fun ModuleAutoMace.trackShield(
    p: LocalPlayer,
    axe: Int,
    mace: Int,
    reach: Double,
    ready: Boolean,
): Boolean {
    if (ready && canStrike(p, reach)) {
        breakShield(p, axe, mace)
        return true
    }
    if (chargeSlot < 0) {
        chargeSlot = fastHotbar(p, true)
        if (chargeSlot >= 0) select(p, chargeSlot)
    }
    return false
}

context(plan: InventoryPlan)
internal suspend fun ModuleAutoMace.breakShield(p: LocalPlayer, axe: Int, initialMace: Int) {
    var mace = initialMace

    if (!select(p, axe)) return
    chargeSlot = -1
    if (!attackEntity(checkNotNull(target), SwingMode.DO_NOT_HIDE)) {
        select(p, heldSlot)
        enter(Phase.RECOVER)
        return
    }
    if (mace >= Inventory.SELECTION_SIZE) {

        maceSource = mace
        maceHotbar = (heldSlot + 1) % Inventory.SELECTION_SIZE
        if (maceHotbar == axeHotbar) maceHotbar = (maceHotbar + 1) % Inventory.SELECTION_SIZE
        swap(maceSource, maceHotbar)
        mace = maceHotbar
    }
    chargeSlot = mace
    select(p, mace)
    enter(Phase.SHIELD_SMASH)
}

context(plan: InventoryPlan)
internal suspend fun ModuleAutoMace.attackMace(p: LocalPlayer, slot: Int): Boolean {
    if (slot < 0 || !p.getInventory().getItem(slot).`is`(Items.MACE)) return false
    healthBeforeHit = checkNotNull(target).getHealth() + checkNotNull(target).getAbsorptionAmount()
    val burst: Boolean = p.getInventory().getItem(slot).getEnchantment(Enchantments.WIND_BURST) > 0
    val swing: () -> Boolean = {
        val enemy = target
        enemy != null &&
            valid(enemy) &&
            canStrike(p, p.entityInteractionRange()) &&
            attackEntity(enemy, SwingMode.DO_NOT_HIDE)
    }
    val attacked: Boolean = if (phase == Phase.SHIELD_SMASH) swing() else withItem(p, slot, swing)
    if (!attacked) return false
    releaseHand(p)
    burstHit = burst
    enter(Phase.HIT)
    return true
}

internal fun ModuleAutoMace.selectNextTarget(p: LocalPlayer) {
    releaseHand(p)
    val radius: Double = targetRange
    val hasPearl: Boolean = pearl(p) >= 0 && charge(p) >= 0
    val pursuit: Double =
        if (hasPearl || wings(p) >= 0) {
            radius
        } else {
            Math.min(radius, if (spear(p) >= 0) 18.0 else 8.0)
        }
    val previous = target
    target =
        p.level()
            .getEntitiesOfClass(
                LivingEntity::class.java,
                p.getBoundingBox().inflate(pursuit, 50.0, pursuit),
                { e ->
                    e !== previous &&
                        valid(e) &&
                        inRange(p, e, pursuit, true) &&
                        p.hasLineOfSight(e)
                },
            )
            .minByOrNull(p::distanceToSqr)
    if (
        target == null &&
            previous != null &&
            valid(previous) &&
            inRange(p, previous, radius, true) &&
            p.hasLineOfSight(previous)
    ) {
        target = previous
    }
}

internal fun ModuleAutoMace.canStillSmash(p: LocalPlayer, reach: Double): Boolean {
    val enemy = target ?: return false
    if (!p.hasLineOfSight(enemy)) return false
    val minimumY = enemy.y + p.eyeHeight
    return PlayerSimulationCache.getSimulationForLocalPlayer().simulateBetween(1..5)
        .map { it.pos.add(0.0, p.eyeHeight.toDouble(), 0.0) }
        .takeWhile { it.y > minimumY }
        .any { enemy.boundingBox.distanceToSqr(it) < reach * reach }
}

internal fun ModuleAutoMace.prepareSmashHand(p: LocalPlayer, reach: Double, swordCharge: Float) {
    if (!autoSwap || !p.getInventory().getItem(heldSlot).`is`(ItemTags.SWORDS)) {
        releaseHand(p)
        return
    }

    val strikeY = checkNotNull(target).boundingBox.maxY + reach - p.eyeHeight
    val remaining = PlayerSimulationCache.getSimulationForLocalPlayer().simulateBetween(0..60)
        .takeWhile { it.pos.y > strikeY || it.deltaMovement.y > 0 }
        .count().coerceAtMost(60)
    val swordDelay: Double = 20 / p.getInventory().getItem(heldSlot).attackSpeed
    val emptyDelay: Double = 20 / ItemStack.EMPTY.attackSpeed
    if (
        !preferEmpty(
            remaining,
            swordDelay,
            emptyDelay,
            swordCharge.toDouble(),
            chargeSlot >= 0,
        )
    ) {
        releaseHand(p)
    } else if (chargeSlot < 0) {
        chargeSlot = fastHotbar(p)
        if (chargeSlot >= 0) select(p, chargeSlot)
    }
}
