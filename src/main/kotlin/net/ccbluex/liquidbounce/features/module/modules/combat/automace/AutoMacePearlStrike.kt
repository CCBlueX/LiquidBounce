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
import net.ccbluex.liquidbounce.utils.entity.lag
import net.minecraft.SharedConstants
import net.ccbluex.liquidbounce.utils.entity.ping
import net.ccbluex.liquidbounce.utils.entity.PlayerSimulationCache
import net.ccbluex.liquidbounce.features.module.modules.combat.automace.ModuleAutoMace.Phase
import net.ccbluex.liquidbounce.utils.inventory.InventoryPlan
import net.minecraft.client.player.LocalPlayer
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3

internal fun ModuleAutoMace.elevated(p: LocalPlayer, e: LivingEntity): Boolean {
    return !e.onGround() && e.getY() > p.getY() && p.distanceToSqr(e) <= targetRange * targetRange
}

context(_: InventoryPlan)
internal suspend fun ModuleAutoMace.throwAtTarget(p: LocalPlayer, enemy: LivingEntity): Boolean {
    if (availablePearl(p) < 0 || mace(p, hotbarOnly = true) < 0 || !p.hasLineOfSight(enemy)) return false
    val inherited = movement(p)
    val plan = pearlStrikePlan(p, enemy, inherited) ?: return false
    val slot = availablePearl(p)
    if (slot < 0 || !launchPearl(p, slot, plan, inherited, Phase.STRIKE_PEARL)) return false
    target = enemy
    arrivalTick = -1
    releaseHand(p)
    val fast = fastStrikeSlot(p)
    if (heldSlot < 0) {
        equip(p, if (fast >= 0) fast else mace(p, hotbarOnly = true))
    } else if (fast in 0..<Inventory.SELECTION_SIZE) {
        chargeSlot = fast
        select(p, fast)
    }
    return true
}

private fun ModuleAutoMace.fastStrikeSlot(p: LocalPlayer): Int {
    if (!autoSwap) return -1
    val fast = fastHotbar(p)
    return if (fast >= 0) fast else find(p, ModuleAutoMace::fastItem)
}

private fun pearlStrikePlan(p: LocalPlayer, enemy: LivingEntity, inherited: Vec3): AutoMaceFlightPlan? {
    val eye = p.eyePosition
    val baseBox = enemy.boundingBox.move(enemy.position().reverse().subtract(eye))
    val reach = p.entityInteractionRange()
    val eyeHeight = p.eyeHeight.toDouble()
    val pingTicks = p.ping / SharedConstants.MILLIS_PER_TICK.toDouble()
    if (enemy is Player) {
        val forecast = PlayerSimulationCache.getSimulationForOtherPlayers(enemy)
        val lead = 2 + enemy.lag.toInt().coerceIn(0, 12)
        return directHit(inherited, lead, eyeHeight, reach) { age ->
            baseBox.move(forecast.getSnapshotAt(age).pos)
        }
    }
    val box = baseBox.move(reportedPosition(enemy))
    val gravity = if (hasBallisticMotion(enemy)) enemy.gravity else 0.0
    return directHit(
        initialTarget = AutoMaceFlightPlan.TargetStep(box, enemy.deltaMovement),
        inherited = inherited,
        leadTicks = 2 + Math.round(pingTicks).toInt().coerceIn(0, 3),
        eyeHeight = eyeHeight,
        reach = reach,
        advance = { predictStrikeTarget(enemy, eye, gravity, it) },
    )
}

private fun hasBallisticMotion(enemy: LivingEntity): Boolean {
    return !enemy.isNoGravity && !enemy.isFallFlying && !enemy.isInLiquid && !enemy.isPassenger
}

private fun predictStrikeTarget(
    enemy: LivingEntity,
    eye: Vec3,
    gravity: Double,
    step: AutoMaceFlightPlan.TargetStep,
): AutoMaceFlightPlan.TargetStep {
    val moved = Entity.collideBoundingBox(enemy, step.motion, step.box.move(eye), enemy.level(), emptyList())
    val motion = Vec3(
        if (moved.x == step.motion.x) moved.x else 0.0,
        if (moved.y == step.motion.y) moved.y else 0.0,
        if (moved.z == step.motion.z) moved.z else 0.0,
    )
    val fallSpeed = (motion.y - gravity) * LivingEntity.BASE_VERTICAL_AIR_DRAG
    val next = if (hasBallisticMotion(enemy)) {
        Vec3(motion.x * LivingEntity.BASE_HORIZONTAL_AIR_DRAG, fallSpeed, motion.z * LivingEntity.BASE_HORIZONTAL_AIR_DRAG)
    } else {
        motion
    }
    return AutoMaceFlightPlan.TargetStep(step.box.move(moved), next)
}

private fun reportedPosition(enemy: LivingEntity): Vec3 {
    val interpolation = enemy.getInterpolation().target()
    return if (enemy.isInterpolating() && interpolation != null) {
        interpolation.position()
    } else {
        enemy.position()
    }
}

context(plan: InventoryPlan)
internal suspend fun ModuleAutoMace.finishPearlStrike(p: LocalPlayer) {
    if (
        !airPearlStrike ||
            !valid(target) ||
            (if (arrivalTick < 0) {
                ticks > checkNotNull(flight).tick + 12
            } else {
                ticks - arrivalTick > PEARL_STRIKE_WINDOW
            })
    ) {
        reset(p)
        return
    }
    if (arrivalTick < 0) return

    peakY = p.getY()
    windImpactY = Double.POSITIVE_INFINITY
    val reach: Double = p.entityInteractionRange()
    val box: AABB =
        checkNotNull(target)
            .getBoundingBox()
            .move(reportedPosition(checkNotNull(target)).subtract(checkNotNull(target).position()))
    aimForStrike(reach, p.eyePosition, box)
    if (canStrike(p, reach, box)) {
        val slot: Int = if (autoSwap) mace(p, hotbarOnly = true) else heldSlot
        if (!InventoryManager.isInventoryOpen && !attackMace(p, slot)) reset(p)
    }
}
