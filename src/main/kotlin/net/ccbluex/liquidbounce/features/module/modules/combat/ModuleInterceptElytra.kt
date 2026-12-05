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
package net.ccbluex.liquidbounce.features.module.modules.combat

import net.ccbluex.liquidbounce.event.events.RotationUpdateEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.utils.aiming.RotationManager
import net.ccbluex.liquidbounce.utils.aiming.RotationsValueGroup
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.aiming.projectiles.SituationalProjectileAngleCalculator
import net.ccbluex.liquidbounce.utils.client.RestrictedSingleUseAction
import net.ccbluex.liquidbounce.utils.combat.TargetPriority
import net.ccbluex.liquidbounce.utils.combat.TargetSelector
import net.ccbluex.liquidbounce.utils.entity.PlayerSimulationCache
import net.ccbluex.liquidbounce.utils.entity.ping
import net.ccbluex.liquidbounce.utils.entity.rotation
import net.ccbluex.liquidbounce.utils.inventory.HotbarItemSlot
import net.ccbluex.liquidbounce.utils.inventory.Slots
import net.ccbluex.liquidbounce.utils.inventory.useHotbarSlotOrOffhand
import net.ccbluex.liquidbounce.utils.kotlin.Priority
import net.ccbluex.liquidbounce.utils.kotlin.random
import net.ccbluex.liquidbounce.utils.render.trajectory.TrajectoryInfo
import net.minecraft.SharedConstants
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.Items

object ModuleInterceptElytra : ClientModule("InterceptElytra", ModuleCategories.COMBAT) {

    private val targetSelector = tree(TargetSelector(TargetPriority.DISTANCE, float("Range", 32f, 10f..64f)))
    private val rotations = tree(RotationsValueGroup(this))
    private val aimOffThreshold by float("AimOffThreshold", 2f, 0.5f..10f)
    private val slotResetDelay by intRange("SlotResetDelay", 0..0, 0..20, "ticks")
    private val considerInventory by boolean("ConsiderInventory", true)

    @Suppress("unused")
    private val rotationUpdateHandler = handler<RotationUpdateEvent> {
        val slot = Slots.OffhandWithHotbar.findSlot(Items.WIND_CHARGE) ?: return@handler
        if (player.isUsingItem) {
            return@handler
        }

        val rotation = targetSelector.targets().firstNotNullOfOrNull(::interceptRotation) ?: return@handler
        val tick = player.tickCount

        RotationManager.setRotationTarget(
            rotations.toRotationTarget(
                rotation,
                considerInventory = considerInventory,
                whenReached = RestrictedSingleUseAction({ player.tickCount == tick && canThrow(slot, rotation) }) {
                    val (yaw, pitch) = rotation.normalize()
                    useHotbarSlotOrOffhand(slot, slotResetDelay.random(), yaw, pitch)
                },
            ),
            Priority.IMPORTANT_FOR_USAGE_2,
            this,
        )
    }

    private fun canThrow(slot: HotbarItemSlot, rotation: Rotation) =
        !player.cooldowns.isOnCooldown(slot.itemStack) &&
            (RotationManager.currentRotation ?: player.rotation).directionAngleTo(rotation) <= aimOffThreshold

    private fun interceptRotation(target: LivingEntity): Rotation? {
        if (target !is Player || !target.isFallFlying || !player.hasLineOfSight(target)) {
            return null
        }

        val lag = target.type.updateInterval() + 2 + player.ping / SharedConstants.MILLIS_PER_TICK
        val forecast = PlayerSimulationCache.getSimulationForOtherPlayers(target)

        return SituationalProjectileAngleCalculator.calculateAngleFor(
            TrajectoryInfo.WIND_CHARGE,
            sourcePos = player.eyePosition,
            targetPosFunction = { ticks -> forecast.getSnapshotAt(ticks.toInt() + lag).pos },
            targetShape = target.dimensions,
        )
    }
}
