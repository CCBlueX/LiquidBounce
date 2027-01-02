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
import net.ccbluex.liquidbounce.utils.math.getNearestPoint
import net.minecraft.world.phys.shapes.CollisionContext
import net.ccbluex.liquidbounce.utils.render.trajectory.TrajectoryInfo
import net.ccbluex.liquidbounce.utils.entity.PlayerSimulationCache
import net.ccbluex.liquidbounce.utils.entity.fallingPlayer
import net.ccbluex.liquidbounce.features.module.modules.combat.automace.ModuleAutoMace.Phase
import net.ccbluex.liquidbounce.features.module.modules.combat.automace.ModuleAutoMace.Prediction
import net.ccbluex.liquidbounce.utils.aiming.RotationManager
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.inventory.InventoryPlan
import net.ccbluex.liquidbounce.utils.item.getEnchantment
import net.ccbluex.liquidbounce.utils.movement.DirectionalInput
import net.minecraft.client.player.LocalPlayer
import net.minecraft.core.component.DataComponents
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.ai.attributes.Attributes
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.enchantment.Enchantments
import net.minecraft.world.phys.Vec3

private fun glideRotation(p: LocalPlayer, enemy: LivingEntity): Rotation =
    Rotation(Rotation.lookingAt(enemy.position(), p.position()).yaw, AutoMaceFlightModels.GLIDE_PITCH)

internal fun ModuleAutoMace.updateGlideRotation(p: LocalPlayer) {
    val enemy = target ?: return
    if (phase == Phase.GLIDE_PREPARE && canOpenWings(p, enemy)) {
        val look = glideRotation(p, enemy)
        aim(look)
        if (p.deltaMovement.y <= 0) startGlide(p, look)
    } else if (phase == Phase.GLIDE && valid(enemy)) {
        aim(glideRotation(p, enemy))
    }
}

internal fun ModuleAutoMace.canOpenWings(p: LocalPlayer, enemy: LivingEntity): Boolean =
    elytraChase && valid(enemy) && p.hasLineOfSight(enemy) && !p.onGround() && p.y - enemy.y >= 2.5 &&
        !inRange(p, enemy, p.entityInteractionRange(), true)

context(plan: InventoryPlan)
internal suspend fun ModuleAutoMace.prepareGlide(p: LocalPlayer, reach: Double): Boolean {
    val enemy = target ?: return false
    val canDeploy = elytraChase && !glideUsed && !protectedFall && !p.onGround()
    if (!canDeploy || p.deltaMovement.y > LivingEntity.BASE_JUMP_POWER ||
        p.y - enemy.y < 2.5 || !p.hasLineOfSight(enemy)) {
        return false
    }
    val offset = enemy.position().subtract(p.position())
    if (
        offset.horizontalDistance() <= reach ||
            offset.subtract(p.getDeltaMovement().scale(5.0)).horizontalDistance() <= reach
    ) {
        return false
    }
    val source: Int = wings(p)
    if (source < 0 || !stowedElytra.isEmpty) return false
    if (!equipGlideChest(p, source)) return false
    glideUsed = true
    releaseHand(p)
    enter(Phase.GLIDE_PREPARE)
    return true
}

context(_: InventoryPlan)
internal suspend fun ModuleAutoMace.equipGlideChest(p: LocalPlayer, source: Int): Boolean {
    if (chestSource >= 0) return true
    val chest = p.getItemBySlot(EquipmentSlot.CHEST)
    val wearing = usableWings(chest)
    val original = if (wearing) p.inventory.getItem(source).copy() else chest.copy()
    if (!wearing && !trySwapChest(source)) return false
    chestSource = source
    startedWithElytra = wearing
    savedChest = original
    return true
}

private fun ModuleAutoMace.startGlide(p: LocalPlayer, look: Rotation) {
    if (InventoryManager.isInventoryOpen || !p.inventoryMenu.carried.isEmpty) return
    if (!usableWings(p.getItemBySlot(EquipmentSlot.CHEST)) ||
        RotationManager.actualServerRotation.directionAngleTo(look) > 0.5f || !p.tryToStartFallFlying()) {
        return
    }

    p.connection.send(
        ServerboundPlayerCommandPacket(
            p,
            ServerboundPlayerCommandPacket.Action.START_FALL_FLYING,
        )
    )
    enter(Phase.GLIDE)
}

internal fun ModuleAutoMace.continueGlide(p: LocalPlayer): Boolean {
    val enemy = target ?: return false
    val airborne = p.isFallFlying && !p.onGround() && !p.horizontalCollision
    val wings = usableWings(p.getItemBySlot(EquipmentSlot.CHEST))
    if (!elytraChase || !airborne || !wings || ticks >= 100) {
        return false
    }
    if (!valid(enemy) || !p.hasLineOfSight(enemy)) return false
    peakY = Math.max(peakY, p.getY())
    val offset = enemy.position().subtract(p.position())
    val gap: Double = offset.horizontalDistance()
    val forecast = if (elytraPrediction == Prediction.NEURAL) forecastGlide(p, glideRotation(p, enemy)) else null
    val reach = p.entityInteractionRange()

    if (
        gap > targetRange ||
            gap <= reach ||
            offset.y > -3 && p.getDeltaMovement().y <= 0
    ) {
        return false
    }
    if (forecast == null) return offset.subtract(p.deltaMovement.scale(5.0)).horizontalDistance() > reach
    return !shouldDismount(offset, enemy.deltaMovement, p.deltaMovement, forecast, reach)
}

context(_: InventoryPlan)
internal suspend fun ModuleAutoMace.tryLunge(p: LocalPlayer, reach: Double): Boolean {
    val slot = spear(p)
    val enemy = target ?: return false
    val delta = enemy.position().subtract(p.position())
    if (slot < 0 || delta.horizontalDistance() <= reach || DirectionalInput(mc.options).isMoving ||
        !p.hasLineOfSight(enemy)) {
        return false
    }
    if (chaseAtApex && p.deltaMovement.y > 0.65) return false
    val item = p.inventory.getItem(slot)
    val level = item.getEnchantment(Enchantments.LUNGE)
    val rotation = lungeRotation(p, delta, level) ?: return false
    return executeLunge(p, slot, item, rotation)
}

private fun ModuleAutoMace.lungeRotation(p: LocalPlayer, delta: Vec3, level: Int): Rotation? {
    val motion = p.deltaMovement
    val exitY = p.y + minOf(0.0, delta.y + 2)
    val time = PlayerSimulationCache.getSimulationForLocalPlayer().simulateBetween(1..24)
        .takeWhile { it.pos.y > exitY }
        .count()
    val travel = (1 - Math.pow(0.91, maxOf(4, time).toDouble())) / 0.09
    val need = delta.scale(1 / travel).subtract(motion)
    if (need.x * delta.x + need.z * delta.z <= 0.08 * delta.horizontalDistance()) return null
    val pitch = Math.toDegrees(Math.acos(minOf(1.0, need.horizontalDistance() / (0.458 * level))))
    val geometric = Rotation(Rotation.fromRotationVec(need).yaw, pitch.toFloat())
    return if (spearPrediction == Prediction.NEURAL) neuralLunge(p, geometric, delta, travel, level) else geometric
}

context(_: InventoryPlan)
private suspend fun ModuleAutoMace.executeLunge(
    p: LocalPlayer,
    slot: Int,
    item: ItemStack,
    rotation: Rotation,
): Boolean {
    if (chargeSlot < 0) {
        chargeSlot = fastHotbar(p)
        if (chargeSlot < 0) return false
        select(p, chargeSlot)
        aim(rotation)
        return true
    }
    aim(rotation)
    if (chaseAtApex || p.tickCount < nextStab || p.getAttackStrengthScale(0.5f) < 0.99f ||
        RotationManager.serverRotation.directionAngleTo(rotation) > 8) {
        return true
    }
    val piercing = item.get(DataComponents.PIERCING_WEAPON)
    if (piercing != null) {
        val animation = item.attackAnimation
        val used = withItem(p, slot) {
            if (RotationManager.actualServerRotation.directionAngleTo(rotation) > 8) return@withItem false
            checkNotNull(mc.gameMode).piercingAttack(animation, piercing)
            true
        }
        if (!used) return false
        nextStab = p.tickCount + 5
    }
    return piercing != null
}

context(plan: InventoryPlan)
internal suspend fun ModuleAutoMace.protect(p: LocalPlayer) {
    if (InventoryManager.isInventoryOpen) return
    if (protectedFall || !clutch || p.getDeltaMovement().y >= 0 || p.fallDistance < 2) return
    val slot: Int = charge(p, hotbarOnly = true)
    if (slot < 0) return
    val collision = p.fallingPlayer(RotationManager.movementYaw).findCollision(16) ?: return
    val block = collision.pos ?: return
    val forecast = PlayerSimulationCache.getSimulationForLocalPlayer()
    val feet = forecast.getSnapshotAt(collision.tick + 1).pos
    val shape = p.level().getBlockState(block).getCollisionShape(p.level(), block, CollisionContext.of(p))
    val support = shape.toAabbs().map { it.move(block) }.minByOrNull { it.distanceToSqr(feet) } ?: return
    if (!needsClutch(
            peakY,
            windImpactY,
            support.maxY,
            p.getAttributeValue(Attributes.SAFE_FALL_DISTANCE),
            p.getAttributeValue(Attributes.FALL_DAMAGE_MULTIPLIER),
        )
    ) {
        return
    }
    val surface = Vec3(feet.x, support.maxY, feet.z)
    val inside = support.getNearestPoint(surface).lerp(support.center, 0.05)
    val impact = Vec3(inside.x, support.maxY, inside.z)
    val flight = impact.subtract(p.eyePosition)
    val inherited = movement(p).dot(flight.normalize())
    val speed = TrajectoryInfo.WIND_CHARGE.initialVelocity + inherited
    if (speed <= 0) return
    val flightTicks = ceil(flight.length() / speed).toInt()
    val ready = aimProjectile(Rotation.lookingAt(impact, p.eyePosition))
    isAimingClutch = true
    if (ready && flightTicks <= 4 && collision.tick <= flightTicks &&
        useProjectile(p, slot, RotationManager.actualServerRotation)
    ) {
        protectedFall = true
        if (phase != Phase.HIT && phase != Phase.LAND) enter(Phase.RECOVER)
    }
}
