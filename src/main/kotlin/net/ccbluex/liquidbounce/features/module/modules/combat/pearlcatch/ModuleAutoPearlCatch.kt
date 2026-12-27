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
package net.ccbluex.liquidbounce.features.module.modules.combat.pearlcatch

import net.ccbluex.liquidbounce.event.events.PacketEvent
import net.ccbluex.liquidbounce.event.events.RotationUpdateEvent
import net.ccbluex.liquidbounce.event.events.TransferOrigin
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.event.requires
import net.ccbluex.liquidbounce.event.tickConditional
import net.ccbluex.liquidbounce.event.tickHandler
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.utils.aiming.PostRotationExecutor
import net.ccbluex.liquidbounce.utils.aiming.RotationManager
import net.ccbluex.liquidbounce.utils.aiming.RotationTarget
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.client.SilentHotbar
import net.ccbluex.liquidbounce.utils.entity.useItem
import net.ccbluex.liquidbounce.utils.inventory.ArmorItemSlot
import net.ccbluex.liquidbounce.utils.inventory.HotbarItemSlot
import net.ccbluex.liquidbounce.utils.inventory.InventoryAction
import net.ccbluex.liquidbounce.utils.inventory.PlayerInventoryConstraints
import net.ccbluex.liquidbounce.utils.inventory.Slots
import net.ccbluex.liquidbounce.utils.inventory.inventoryPlan
import net.ccbluex.liquidbounce.utils.item.isGlider
import net.ccbluex.liquidbounce.utils.kotlin.Priority
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.Relative
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl
import net.minecraft.world.item.Item
import net.minecraft.world.item.Items
import net.minecraft.world.phys.Vec3

object ModuleAutoPearlCatch : ClientModule("AutoPearlCatch", ModuleCategories.COMBAT, disableOnQuit = true) {
    private val equipElytra by boolean("EquipElytra", true)
    private val constraints = tree(PlayerInventoryConstraints())
    private val elytraSlots = Slots.Hotbar + Slots.Inventory + HotbarItemSlot.OFFHAND
    private var throwRequest: ThrowRequest? = null
    private var isWaitingForTeleport = false
    private var teleportDestination: Vec3? = null
    private var shouldEquip = false

    override fun onDisabled() {
        throwRequest = null
        isWaitingForTeleport = false
        teleportDestination = null
        shouldEquip = false
    }

    @Suppress("unused")
    private val repeatable = tickHandler {
        try {
            val thrower = player
            requires { mc.player === thrower && thrower.isAlive }
            runCatch()
        } finally {
            if (enabled) {
                enabled = false
            }
        }
    }

    private suspend fun runCatch() {
        if (readySlot(Items.WIND_CHARGE) == null || player.isUsingItem || mc.gui.screen() != null) {
            return
        }

        val pearl = launchPearl() ?: return
        val launchHeight = player.y
        var intercept: AutoPearlCatchIntercept? = null
        val fired = launch(Items.WIND_CHARGE) {
            intercept = if (pearl.isRemoved) null else findAutoPearlCatchIntercept(player, pearl)
            intercept?.rotation
        }
        if (!fired) {
            return
        }

        isWaitingForTeleport = true
        fun hasArrived(): Boolean {
            val destination = teleportDestination ?: return false
            return pearl.isRemoved && destination.y > launchHeight + 4.0 &&
                destination.closerThan(pearl.position(), 4.0) && destination.closerThan(player.position(), 2.0)
        }
        tickConditional(checkNotNull(intercept).ticks + 12, ::hasArrived)
        if (hasArrived() && equipElytra) {
            shouldEquip = true
            tickConditional(30) { !shouldEquip }
        }
    }

    private suspend fun launchPearl(): ThrownEnderpearl? {
        val before = ownedPearls().map { it.id }.toHashSet()
        if (!launch(Items.ENDER_PEARL) { Rotation(player.yRot, -75f) }) {
            return null
        }
        var pearl: ThrownEnderpearl? = null
        tickConditional(15) {
            pearl = ownedPearls().firstOrNull { it.id !in before }
            pearl != null
        }
        return pearl
    }

    private fun ownedPearls() = world.entitiesForRendering().asSequence()
        .filterIsInstance<ThrownEnderpearl>()
        .filter { it.owner === player && !it.isRemoved }

    private fun readySlot(item: Item) = Slots.OffhandWithHotbar.findSlot(item)
        ?.takeUnless { player.cooldowns.isOnCooldown(it.itemStack) }

    private suspend fun launch(item: Item, rotation: () -> Rotation?): Boolean {
        val request = ThrowRequest(item, rotation)
        throwRequest = request
        try {
            tickConditional(12) { request.used != null }
            return request.used == true
        } finally {
            if (throwRequest === request) {
                throwRequest = null
            }
        }
    }

    @Suppress("unused")
    private val rotationUpdateHandler = handler<RotationUpdateEvent> {
        val request = throwRequest ?: return@handler
        if (request.used != null) {
            return@handler
        }
        val aim = request.rotation() ?: return@handler
        val target = RotationTarget(aim.yaw, aim.pitch)
        RotationManager.setRotationTarget(target, Priority.IMPORTANT_FOR_USAGE_2, this) { going ->
            PostRotationExecutor.useItem(this) {
                if (throwRequest === request) {
                    request.used = throwAt(request.item, going)
                }
            }
            true
        }
    }

    private fun throwAt(item: Item, rotation: Rotation): Boolean {
        val slot = readySlot(item) ?: return false
        return !player.isUsingItem && mc.gui.screen() == null &&
            SilentHotbar.selectSlotSilently(this, slot, ticksUntilReset = 1) &&
            useItem(slot.useHand, rotation.yaw, rotation.pitch) is InteractionResult.Success
    }

    private class ThrowRequest(val item: Item, val rotation: () -> Rotation?) {
        var used: Boolean? = null
    }

    @Suppress("unused")
    private val packetHandler = handler<PacketEvent> { event ->
        val packet = event.packet as? ClientboundPlayerPositionPacket ?: return@handler
        if (event.origin != TransferOrigin.INCOMING || event.isCancelled ||
            Relative.X in packet.relatives || Relative.Y in packet.relatives || Relative.Z in packet.relatives) {
            return@handler
        }
        val destination = packet.change.position
        mc.execute {
            if (running && isWaitingForTeleport) {
                teleportDestination = destination
            }
        }
    }

    @Suppress("unused")
    private val equipHandler = inventoryPlan(constraints) {
        if (!shouldEquip || !player.containerMenu.carried.isEmpty) {
            return@inventoryPlan
        }
        val chest = ArmorItemSlot.CHEST
        val slot = elytraSlots.findSlot { it.isGlider && !it.nextDamageWillBreak() }
        if (!chest.itemStack.isGlider && slot != null) {
            perform(
                listOfNotNull(
                    InventoryAction.Click.performPickup(slot = slot),
                    InventoryAction.Click.performPickup(slot = chest),
                    InventoryAction.Click.performPickup(slot = slot).takeUnless { chest.itemStack.isEmpty },
                )
            )
        }
        shouldEquip = false
    }
}
