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

import net.ccbluex.liquidbounce.event.events.MovementInputEvent
import net.ccbluex.liquidbounce.features.module.modules.combat.automace.ModuleAutoMace.Phase
import net.ccbluex.liquidbounce.utils.inventory.InventoryRequirements
import net.ccbluex.liquidbounce.utils.movement.DirectionalInput
import net.minecraft.client.player.LocalPlayer
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.phys.Vec3

internal fun ModuleAutoMace.move(p: LocalPlayer, event: MovementInputEvent) {
    if (jumpAt >= 0 && p.tickCount >= jumpAt) {
        if (p.onGround()) event.jump = true
        jumpAt = -1
    }
    val enemy = target ?: return
    if (!autoMove || event.directionalInput.isMoving || !valid(enemy) || event.sneak) return
    val waitingForPearl = rebound && chain && p.deltaMovement.y > 0 &&
        wantsAirPearl(p, enemy.position().subtract(p.position()).horizontalDistance())
    if (waitingForPearl || !shouldMove(p, enemy)) return

    val offset: Vec3 =
        enemy.position()
            .add(enemy.deltaMovement.scale(2.0))
            .subtract(p.position())
            .subtract(p.getDeltaMovement().scale(5.0))
    if (offset.horizontalDistance() < 0.45) return
    val yaw: Double = Math.toRadians(p.getYRot().toDouble())
    val forward: Double =
        (offset.z * Math.cos(yaw) - offset.x * Math.sin(yaw)) / offset.horizontalDistance()
    val left: Double =
        (offset.x * Math.cos(yaw) + offset.z * Math.sin(yaw)) / offset.horizontalDistance()
    event.directionalInput =
        DirectionalInput(forward > 0.38, forward < -0.38, left > 0.38, left < -0.38)
}

private fun ModuleAutoMace.shouldMove(p: LocalPlayer, enemy: LivingEntity): Boolean = when (phase) {
    Phase.TRACK, Phase.GLIDE_PREPARE -> true
    Phase.STRIKE_PEARL -> arrivalTick >= 0 &&
        ticks - arrivalTick <= ModuleAutoMace.PEARL_STRIKE_WINDOW &&
        inRange(p, enemy, p.entityInteractionRange() + 1.5, false)
    Phase.AIM, Phase.LAUNCH -> !boostPending && wings(p) >= 0 &&
        (phase != Phase.AIM || InventoryRequirements.NO_MOVEMENT !in inventoryConstraints.requirements) &&
        enemy.position().subtract(p.position()).horizontalDistance() > 6
    else -> false
}
