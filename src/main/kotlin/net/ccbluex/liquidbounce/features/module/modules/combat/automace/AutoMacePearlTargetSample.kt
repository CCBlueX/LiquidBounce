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

import net.ccbluex.liquidbounce.features.module.modules.combat.automace.ModuleAutoMace.Phase
import net.ccbluex.liquidbounce.utils.inventory.InventoryPlan
import net.minecraft.client.player.LocalPlayer
import net.minecraft.world.entity.player.Inventory
import net.minecraft.core.Direction.Axis
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3

internal data class AutoMacePearlTargetSample(
    val entity: LivingEntity,
    val position: Vec3,
    val tick: Int,
    val observedUpdate: Boolean,
    val velocity: Vec3?,
)

internal fun ModuleAutoMace.elevated(p: LocalPlayer, e: LivingEntity): Boolean {
    return !e.onGround() && e.getY() > p.getY() && p.distanceToSqr(e) <= targetRange * targetRange
}

context(_: InventoryPlan)
internal suspend fun ModuleAutoMace.throwAtTarget(p: LocalPlayer, enemy: LivingEntity): Boolean {
    if (availablePearl(p) < 0 || !p.hasLineOfSight(enemy)) return false
    val reported = reportedPosition(enemy)
    val gravity = if (hasBallisticMotion(enemy)) enemy.gravity else 0.0
    val velocity = if (enemy is Player) samplePearlTarget(p, enemy, reported, gravity) else enemy.deltaMovement
    if (velocity == null) return true
    val inherited = movement(p)
    val plan = pearlStrikePlan(p, enemy, reported, velocity, inherited, gravity) ?: return false
    val slot = availablePearl(p)
    if (slot < 0 || !launchPearl(p, slot, plan, inherited, Phase.STRIKE_PEARL)) return false
    target = enemy
    arrivalTick = -1
    releaseHand(p)
    val fast = fastStrikeSlot(p)
    if (heldSlot < 0) {
        equip(p, if (fast >= 0) fast else mace(p))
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

private fun ModuleAutoMace.pearlStrikePlan(
    p: LocalPlayer,
    enemy: LivingEntity,
    reported: Vec3,
    velocity: Vec3,
    inherited: Vec3,
    gravity: Double,
): AutoMaceFlightPlan? {
    val eye = p.eyePosition
    val box = enemy.boundingBox.move(reported.subtract(enemy.position()).subtract(eye))
    val latency = p.connection.getPlayerInfo(p.uuid)?.latency ?: 0
    val sampleAge = if (enemy is Player && velocity.lengthSqr() > 0) {
        (p.tickCount - checkNotNull(pearlTargetSample).tick).coerceIn(0, 2)
    } else {
        0
    }
    val leadTicks = 2 + Math.round(latency / 50f).coerceIn(0, 3) + sampleAge
    return directHit(
        initialTarget = AutoMaceFlightPlan.TargetStep(box, velocity),
        inherited = inherited,
        leadTicks = leadTicks,
        eyeHeight = p.eyeHeight.toDouble(),
        reach = p.entityInteractionRange(),
        advance = { predictStrikeTarget(enemy, eye, gravity, it) },
    )
}

private fun hasBallisticMotion(enemy: LivingEntity): Boolean {
    if (enemy is Player && enemy.abilities.flying) return false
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
    val next = when {
        !hasBallisticMotion(enemy) -> motion
        enemy is Player -> motion.with(Axis.Y, fallSpeed)
        else -> Vec3(
            motion.x * LivingEntity.BASE_HORIZONTAL_AIR_DRAG,
            fallSpeed,
            motion.z * LivingEntity.BASE_HORIZONTAL_AIR_DRAG,
        )
    }
    return AutoMaceFlightPlan.TargetStep(step.box.move(moved), next)
}

internal fun ModuleAutoMace.reportedPosition(enemy: LivingEntity): Vec3 {
    val interpolation = enemy.getInterpolation().target()
    return if (enemy.isInterpolating() && interpolation != null) {
        interpolation.position()
    } else {
        enemy.position()
    }
}

internal fun ModuleAutoMace.samplePearlTarget(
    p: LocalPlayer,
    enemy: LivingEntity,
    reported: Vec3,
    gravity: Double,
): Vec3? {
    val previous = pearlTargetSample
    val now: Int = p.tickCount
    if (previous == null || previous.entity != enemy || now - previous.tick > 6) {
        pearlTargetSample = AutoMacePearlTargetSample(enemy, reported, now, false, null)
        return null
    }
    val age: Int = now - previous.tick
    if (reported.equals(previous.position)) {

        if (age < 4) return previous.velocity
        return Vec3.ZERO
    }
    val change: Vec3 = reported.subtract(previous.position)
    var velocity: Vec3? = null
    if (previous.observedUpdate && age > 0 && change.lengthSqr() <= 9 * age * age) {
        velocity = velocityAfterSample(change, age, gravity)
    }
    pearlTargetSample = AutoMacePearlTargetSample(enemy, reported, now, true, velocity)
    return velocity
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
        val slot: Int = if (autoSwap) prepareMace(p, 0.0) else heldSlot
        if (!attackMace(p, slot)) reset(p)
    }
}
