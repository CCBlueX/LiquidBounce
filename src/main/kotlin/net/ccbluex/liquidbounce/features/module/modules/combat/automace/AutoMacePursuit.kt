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
import net.ccbluex.liquidbounce.utils.aiming.RotationManager
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.inventory.InventoryPlan
import net.ccbluex.liquidbounce.utils.item.getEnchantment
import net.ccbluex.liquidbounce.utils.movement.DirectionalInput
import net.minecraft.client.player.LocalPlayer
import net.minecraft.core.component.DataComponents
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.ai.attributes.Attributes
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.enchantment.Enchantments
import net.minecraft.world.level.ClipContext
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3

internal fun ModuleAutoMace.steerGlide(p: LocalPlayer) {
    val yaw: Float = Rotation.lookingAt(checkNotNull(target).position(), p.position()).yaw
    aim(Rotation(yaw, -45f))
}

context(plan: InventoryPlan)
internal suspend fun ModuleAutoMace.startGlide(p: LocalPlayer, reach: Double): Boolean {
    if (
        !elytraChase ||
            glideUsed ||
            protectedFall ||
            p.onGround() ||
            p.getDeltaMovement().y > 0 ||
            p.getY() - checkNotNull(target).getY() < 2.5 ||
            !p.hasLineOfSight(checkNotNull(target))
    ) {
        return false
    }
    val offset: Vec3 = checkNotNull(target).position().subtract(p.position())
    if (
        offset.horizontalDistance() <= reach ||
            offset.subtract(p.getDeltaMovement().scale(5.0)).horizontalDistance() <= reach
    ) {
        return false
    }
    val source: Int = wings(p)
    if (source < 0) return false
    glideUsed = true
    releaseHand(p)
    val wearing: Boolean = usableWings(p.getItemBySlot(EquipmentSlot.CHEST))
    chestSource = source
    savedChest =
        (if (wearing) {
                p.getInventory().getItem(source)
            } else {
                p.getItemBySlot(EquipmentSlot.CHEST)
            })
            .copy()
    if (!wearing) swapChest(source)
    if (!usableWings(p.getItemBySlot(EquipmentSlot.CHEST)) || !p.tryToStartFallFlying()) {
        restoreChest(p)
        return false
    }
    p.connection.send(
        ServerboundPlayerCommandPacket(
            p,
            ServerboundPlayerCommandPacket.Action.START_FALL_FLYING,
        )
    )
    enter(Phase.GLIDE)
    steerGlide(p)
    return true
}

internal fun ModuleAutoMace.continueGlide(p: LocalPlayer): Boolean {
    if (
        !elytraChase ||
            !valid(target) ||
            !p.isFallFlying() ||
            p.onGround() ||
            p.horizontalCollision ||
            !usableWings(p.getItemBySlot(EquipmentSlot.CHEST)) ||
            !p.hasLineOfSight(checkNotNull(target)) ||
            ticks >= 100
    ) {
        return false
    }
    peakY = Math.max(peakY, p.getY())
    val offset: Vec3 = checkNotNull(target).position().subtract(p.position())
    val gap: Double = offset.horizontalDistance()

    if (
        gap > targetRange ||
            gap <= p.entityInteractionRange() ||
            offset.subtract(p.getDeltaMovement().scale(5.0)).horizontalDistance() <=
                p.entityInteractionRange() ||
            offset.y > -3 && p.getDeltaMovement().y <= 0
    ) {
        return false
    }
    steerGlide(p)
    return true
}

context(plan: InventoryPlan)
internal suspend fun ModuleAutoMace.tryLunge(p: LocalPlayer, reach: Double): Boolean {
    val slot: Int = spear(p)
    val delta: Vec3 = checkNotNull(target).position().subtract(p.position())
    val distance: Double = delta.horizontalDistance()
    if (
        slot < 0 ||
            distance <= reach ||
            DirectionalInput(mc.options).isMoving ||
            !p.hasLineOfSight(checkNotNull(target))
    ) {
        return false
    }

    var height: Double = Math.max(0.0, -delta.y - 2)
    var vy: Double = p.getDeltaMovement().y
    var time: Int = 0
    while (height > 0 && time < 24) {
        height += vy
        vy = (vy - 0.08) * 0.98
        time++
    }
    val travel: Double = (1 - Math.pow(0.91, (Math.max(4, time)).toDouble())) / 0.09
    val need: Vec3 = delta.scale(1 / travel).subtract(p.getDeltaMovement())
    if (need.x * delta.x + need.z * delta.z <= 0.08 * distance) {
        return false
    }
    val level: Int = p.getInventory().getItem(slot).getEnchantment(Enchantments.LUNGE)
    val pitch: Float =
        (Math.toDegrees(Math.acos(Math.min(1.0, need.horizontalDistance() / (0.458 * level)))))
            .toFloat()
    val rotation: Rotation = Rotation(Rotation.fromRotationVec(need).yaw, pitch)
    if (chaseAtApex && p.getDeltaMovement().y > 0.65) return false
    if (chargeSlot < 0) {
        chargeSlot = fastHotbar(p)
        if (chargeSlot < 0) return false
        select(p, chargeSlot)
        aim(rotation)
        return true
    }
    aim(rotation)
    if (
        chaseAtApex ||
            p.tickCount < nextStab ||
            p.getAttackStrengthScale(0.5f) < 0.99f ||
            RotationManager.serverRotation.directionAngleTo(rotation) > 8
    ) {
        return true
    }
    val item: ItemStack = p.getInventory().getItem(slot)
    val piercing = item.get(DataComponents.PIERCING_WEAPON)
    val animation = item.getAttackAnimation()
    if (piercing == null) return false
    withItem(
        p,
        slot,
        {
            checkNotNull(mc.gameMode).piercingAttack(animation, piercing)
            true
        },
    )
    nextStab = p.tickCount + 5
    return true
}

context(plan: InventoryPlan)
internal suspend fun ModuleAutoMace.protect(p: LocalPlayer) {
    if (protectedFall || !clutch || p.getDeltaMovement().y >= 0 || p.fallDistance < 2) return
    val slot: Int = charge(p)
    if (slot < 0) return
    val velocity: Vec3 = p.getDeltaMovement()
    val feet: Vec3 = p.position()
    val descent: Double = -velocity.y
    val landing: Vec3 = feet.add(velocity.x * 4, -descent * 6 - 1, velocity.z * 4)
    val hit =
        p.level()
            .clip(
                ClipContext(
                    feet,
                    landing,
                    ClipContext.Block.COLLIDER,
                    ClipContext.Fluid.NONE,
                    p,
                )
            )
    if (hit.getType() != HitResult.Type.BLOCK) return
    if (
        !needsClutch(
            peakY,
            windImpactY,
            hit.getLocation().y,
            p.getAttributeValue(Attributes.SAFE_FALL_DISTANCE),
            p.getAttributeValue(Attributes.FALL_DAMAGE_MULTIPLIER),
        )
    ) {
        return
    }
    val down: Rotation = Rotation(p.getYRot(), 90.0f).normalize()
    aim(down)
    if (
        clutchWindow(
            feet.y - hit.getLocation().y,
            p.getEyeHeight().toDouble(),
            movement(p).y,
            velocity.y,
        ) && useProjectile(p, slot, down)
    ) {
        protectedFall = true
        enter(Phase.RECOVER)
    }
}
