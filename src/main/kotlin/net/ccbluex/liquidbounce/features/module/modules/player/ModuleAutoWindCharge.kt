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
package net.ccbluex.liquidbounce.features.module.modules.player

import com.mojang.blaze3d.platform.InputConstants
import net.ccbluex.liquidbounce.config.types.group.ToggleableValueGroup
import net.ccbluex.liquidbounce.event.events.MovementInputEvent
import net.ccbluex.liquidbounce.event.events.RotationUpdateEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.features.module.modules.player.ModuleAutoWindCharge.Rotate.rotations
import net.ccbluex.liquidbounce.utils.aiming.RotationManager
import net.ccbluex.liquidbounce.utils.aiming.RotationsValueGroup
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.aiming.isMetBy
import net.ccbluex.liquidbounce.utils.combat.CombatManager
import net.ccbluex.liquidbounce.utils.entity.fallingPlayer
import net.ccbluex.liquidbounce.utils.entity.getMovementDirectionOfInput
import net.ccbluex.liquidbounce.utils.input.isPressed
import net.ccbluex.liquidbounce.utils.inventory.HotbarItemSlot
import net.ccbluex.liquidbounce.utils.inventory.Slots
import net.ccbluex.liquidbounce.utils.inventory.useHotbarSlotOrOffhand
import net.ccbluex.liquidbounce.utils.kotlin.Priority
import net.ccbluex.liquidbounce.utils.kotlin.random
import net.minecraft.world.item.Items

/**
 * Uses wind charges to boost yourself up when holding jump.
 */
object ModuleAutoWindCharge : ClientModule("AutoWindCharge", ModuleCategories.PLAYER) {

    private object Rotate : ToggleableValueGroup(this, "Rotate", true) {
        val rotations = tree(RotationsValueGroup(this))
    }

    private object HorizontalBoost : ToggleableValueGroup(this, "HorizontalBoost", true) {
        val pitch by floatRange("Pitch", 70f..70f, 0f..90f)
        val boostKey by key("Key", InputConstants.KEY_LCONTROL)
    }

    init {
        treeAll(HorizontalBoost, Rotate)
    }

    private val combatPauseTime by int("CombatPauseTime", 0, 0..40, "ticks")
    private val slotResetDelay by intRange("SlotResetDelay", 0..0, 0..40, "ticks")

    /**
     * How long we stay on the ground while turning down, before jumping without a charge.
     */
    private const val MAX_AIM_TICKS = 10

    private var holdJump = false
    private var aimTicks = 0
    private var horizontalPitch: Float? = null

    override fun onDisabled() {
        holdJump = false
        aimTicks = 0
        horizontalPitch = null
    }

    @Suppress("unused")
    private val movementInputHandler = handler<MovementInputEvent> { event ->
        if (holdJump) {
            event.jump = false
        }
    }

    /**
     * A charge thrown from the ground bursts two ticks later, as it spawns at eye height and flies 1.5 blocks a tick.
     * Jumping one tick after the throw puts our feet right above the burst while the jump still lifts us,
     * so jump and knockback add up.
     */
    @Suppress("unused")
    private val autoWindChargeHandler = handler<RotationUpdateEvent> {
        holdJump = false

        if (player.isFallFlying || player.isSwimming || player.isInLiquid || !mc.options.keyJump.isDown) {
            aimTicks = 0
            return@handler
        }

        val itemSlot = Slots.OffhandWithHotbar.findSlot(Items.WIND_CHARGE) ?: return@handler
        if (player.cooldowns.isOnCooldown(itemSlot.itemStack)) {
            return@handler
        }

        val (yaw, pitch) = throwAngles()
        val isOnGround = player.onGround()

        if (!Rotate.enabled) {
            if (isOnGround) {
                throwCharge(itemSlot, Rotation(yaw ?: player.yRot, pitch).normalize())
            }
            return@handler
        }

        // Face down before landing, so the throw does not wait for the turn
        val turn = Rotation(yaw ?: RotationManager.serverRotation.yaw, pitch)
        if (!isOnGround && !isLandingWithin(rotations.calculateTicks(turn) + 1)) {
            return@handler
        }

        CombatManager.pauseCombatForAtLeast(combatPauseTime)
        // Stays on the ground while turning down, until it gives up and jumps without a charge
        holdJump = isOnGround && aimTicks++ < MAX_AIM_TICKS
        val target = rotations.toRotationTarget(yaw = yaw, pitch = pitch, tolerance = 1f)
        RotationManager.setRotationTarget(target, Priority.IMPORTANT_FOR_USAGE_3, this) { going ->
            if (isOnGround && target.isMetBy(going)) {
                throwCharge(itemSlot, going)
            }
        }
    }

    private fun throwCharge(slot: HotbarItemSlot, rotation: Rotation) {
        aimTicks = 0
        horizontalPitch = null
        holdJump = true
        useHotbarSlotOrOffhand(slot, slotResetDelay.random(), rotation.yaw, rotation.pitch)
    }

    /** Straight down needs no particular yaw; a horizontal boost throws against the direction of the input. */
    private fun throwAngles(): Pair<Float?, Float> {
        if (!HorizontalBoost.enabled || !HorizontalBoost.boostKey.isPressed) {
            return null to 90f
        }

        val pitch = horizontalPitch ?: HorizontalBoost.pitch.random().also { horizontalPitch = it }
        return player.getMovementDirectionOfInput() - 180f to pitch
    }

    private fun isLandingWithin(ticks: Int) =
        player.fallingPlayer(RotationManager.movementYaw).findCollision(ticks) != null

}
