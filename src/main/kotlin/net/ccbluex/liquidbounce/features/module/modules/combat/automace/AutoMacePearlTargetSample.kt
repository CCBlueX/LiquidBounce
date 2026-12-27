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
import net.ccbluex.liquidbounce.utils.inventory.InventoryPlan
import net.minecraft.client.player.LocalPlayer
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

context(plan: InventoryPlan)
internal suspend fun ModuleAutoMace.throwAtTarget(p: LocalPlayer, enemy: LivingEntity): Boolean {
    val slot: Int = availablePearl(p)
    if (slot < 0 || !p.hasLineOfSight(enemy)) return false
    val eye: Vec3 = p.getEyePosition()
    val inherited: Vec3 = movement(p)
    val remotePlayer: Boolean = enemy is Player
    val reported: Vec3 = reportedPosition(enemy)
    val ballistic: Boolean =
        !enemy.isNoGravity() &&
            !enemy.isFallFlying() &&
            !enemy.isInLiquid() &&
            !enemy.isPassenger() &&
            !(enemy is Player && enemy.abilities.flying)
    val gravity: Double = if (ballistic) enemy.getGravity() else 0.0
    val velocity =
        if (remotePlayer) {
            samplePearlTarget(p, enemy, reported, gravity)
        } else {
            enemy.getDeltaMovement()
        }
    if (velocity == null) return true
    val box = enemy.getBoundingBox().move(reported.subtract(enemy.position()).subtract(eye))
    val info = p.connection.getPlayerInfo(p.getUUID())

    var leadTicks: Int =
        2 + (if (info == null) 0 else Math.round(info.getLatency() / 50f).coerceIn(0, 3))
    if (remotePlayer && velocity.lengthSqr() > 0) {
        leadTicks += (p.tickCount - checkNotNull(pearlTargetSample).tick).coerceIn(0, 2)
    }
    val plan =
        directHit(
            AutoMaceFlightPlan.TargetStep(box, velocity),
            inherited,
            leadTicks,
            p.getEyeHeight().toDouble(),
            p.entityInteractionRange(),
            { step ->
                val moved: Vec3 =
                    Entity.collideBoundingBox(
                        enemy,
                        step.motion,
                        step.box.move(eye),
                        p.level(),
                        emptyList(),
                    )
                var motion: Vec3 =
                    Vec3(
                        if (moved.x == step.motion.x) moved.x else 0.0,
                        if (moved.y == step.motion.y) moved.y else 0.0,
                        if (moved.z == step.motion.z) moved.z else 0.0,
                    )
                if (ballistic) {
                    val next: Vec3 = airMotion(motion, gravity)

                    motion = if (remotePlayer) Vec3(motion.x, next.y, motion.z) else next
                }
                AutoMaceFlightPlan.TargetStep(step.box.move(moved), motion)
            },
        )
    if (plan == null || !launchPearl(p, slot, plan, inherited, Phase.STRIKE_PEARL)) return false
    target = enemy
    arrivalTick = -1
    releaseHand(p)
    var fast: Int = if (autoSwap) fastHotbar(p) else -1
    if (fast < 0 && autoSwap) fast = find(p, ModuleAutoMace::fastItem)
    if (heldSlot < 0) {
        equip(p, if (fast >= 0) fast else mace(p))
    } else if (fast >= 0 && fast < 9) {
        chargeSlot = fast
        select(p, fast)
    }
    return true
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
    aimForStrike(p, reach, p.getEyePosition(), box)
    if (canStrike(p, reach, box)) {
        val slot: Int = if (autoSwap) prepareMace(p, 0.0) else heldSlot
        if (!attackMace(p, slot)) reset(p)
    }
}
