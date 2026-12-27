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

import net.ccbluex.liquidbounce.config.types.mapReadOnly
import net.ccbluex.liquidbounce.event.events.MovementInputEvent
import net.ccbluex.liquidbounce.event.events.PacketEvent
import net.ccbluex.liquidbounce.event.events.RotationUpdateEvent
import net.ccbluex.liquidbounce.event.events.TransferOrigin
import net.ccbluex.liquidbounce.event.events.WorldChangeEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.event.requires
import net.ccbluex.liquidbounce.event.waitMatches
import net.ccbluex.liquidbounce.features.global.GlobalSettingsTarget
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.block.SwingMode
import net.ccbluex.liquidbounce.utils.combat.CustomTargets
import net.ccbluex.liquidbounce.utils.entity.useItem
import net.ccbluex.liquidbounce.utils.inventory.ArmorItemSlot
import net.ccbluex.liquidbounce.utils.inventory.HotbarItemSlot
import net.ccbluex.liquidbounce.utils.inventory.InventoryPlan
import net.ccbluex.liquidbounce.utils.inventory.PlayerInventoryConstraints
import net.ccbluex.liquidbounce.utils.inventory.inventoryPlan
import net.ccbluex.liquidbounce.utils.movement.DirectionalInput
import net.minecraft.client.player.LocalPlayer
import net.minecraft.network.protocol.game.ServerboundAcceptTeleportationPacket
import net.minecraft.tags.ItemTags
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.entity.player.Player
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.ClipContext
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3

object ModuleAutoMace : ClientModule("AutoMace", ModuleCategories.COMBAT) {
    internal const val PEARL_STRIKE_WINDOW: Int = 6

    private val targets = tree(CustomTargets(this, GlobalSettingsTarget.combat))
    internal val range by float("Range", 3f, 1f..5f, "m").mapReadOnly(Float::toDouble)
    internal val targetRange by float("TargetRange", 50f, 3f..50f, "m").mapReadOnly(Float::toDouble)
    internal val autoMove by boolean("AutoMove", true)
    internal val silent by boolean("SilentRotation", true)
    internal val autoSwap by boolean("AutoSwap", true)
    internal val shieldSmash by boolean("ShieldSmash", false)
    internal val chain by boolean("WindBurstChain", true)
    internal val clutch by boolean("WindChargeClutch", true)
    internal val inventory by boolean("Inventory", true)
    internal val inventoryConstraints = tree(PlayerInventoryConstraints())
    private val playersOnly by boolean("PlayersOnly", true)
    internal val spearChase by boolean("SpearChase", false)
    internal val elytraChase by boolean("ElytraChase", false)
    internal val airPearlStrike by boolean("AirPearlStrike", false)
    internal val pearlBoost by boolean("PearlBoost", false)
    internal val highAltitude by boolean("HighAltitude", false)

    internal enum class Phase {
        READY,
        AIM,
        HOP,
        APPROACH,
        LAUNCH,
        BOOST,
        WIND_FOLLOW,
        TELEPORT,
        AIR_PEARL,
        STRIKE_PEARL,
        TRACK,
        GLIDE,
        SHIELD_SMASH,
        HIT,
        LAND,
        RECOVER,
    }

    internal var closeBoost: Boolean = false
    internal var arrivalTick: Int = -1
    internal var pearlTargetSample: AutoMacePearlTargetSample? = null
    internal val CHEST_SLOT: Int = checkNotNull(ArmorItemSlot.CHEST.getIdForServer(null))
    internal var chestSource: Int = -1
    internal var savedChest: ItemStack = ItemStack.EMPTY
    internal var glideUsed: Boolean = false
    internal var rebound: Boolean = false
    internal var burstHit: Boolean = false
    internal var airChargeThrown: Boolean = false
    internal var lastAirEye: Vec3? = null
    internal var flight: AutoMaceFlightPlan? = null
    internal var directPearl: Boolean = false
    internal var highFlight: Boolean = false
    internal var pearlEye: Vec3? = null
    internal var pearlVelocity: Vec3? = null
    internal var observedPearl: ThrownEnderpearl? = null
    internal var pearlAt: Int = 0
    internal var boostThrowAt: Int = -1
    internal var followJump: AutoMaceFlightPlan.JumpShot? = null
    internal var launchY: Double = 0.0
    internal var windImpactY: Double = Double.POSITIVE_INFINITY
    internal var windLaunchTick: Int = -1
    internal var boostPending: Boolean = false
    internal var chargeSlot: Int = -1
    internal var nextStab: Int = 0
    internal var chaseAtApex: Boolean = false
    internal var phase: Phase = Phase.READY
    internal var target: LivingEntity? = null
    internal var ticks: Int = 0
    internal var original: Int = -1
    internal var heldSlot: Int = -1
    internal var borrowedWeapon: ItemStack = ItemStack.EMPTY
    internal var borrowed: Int = -1
    internal var maceSource: Int = -1
    internal var maceHotbar: Int = -1
    internal var axeSource: Int = -1
    internal var axeHotbar: Int = -1
    internal var peakY: Double = 0.0
    internal var jumpAt: Int = -1
    internal var protectedFall: Boolean = false
    internal var healthBeforeHit: Float = 0f

    private val combat =
        inventoryPlan(inventoryConstraints) {
            val localPlayer = mc.player ?: return@inventoryPlan
            if (AutoMaceInventoryRestore.isPending) return@inventoryPlan
            requires { mc.player === localPlayer }
            waitMatches(RotationUpdateEvent::class.java, 0) { true }
            context(this) { tick() }
        }
    private val movementHandler = handler<MovementInputEvent> { move(it) }
    private val worldHandler = handler<WorldChangeEvent> { reset(null) }
    private val teleportHandler =
        handler<PacketEvent> { event ->
            if (
                event.origin == TransferOrigin.OUTGOING &&
                    !event.isCancelled &&
                    event.packet is ServerboundAcceptTeleportationPacket &&
                    phase == Phase.STRIKE_PEARL &&
                    arrivalTick < 0
            ) {
                val p = mc.player ?: return@handler
                val plan = flight ?: return@handler
                val origin = pearlEye ?: return@handler
                val velocity = pearlVelocity ?: return@handler
                val landing = origin.add(position(velocity, plan.tick - 1))
                if (p.position().distanceToSqr(landing) <= 9) arrivalTick = ticks
            }
        }

    internal fun enter(next: Phase) {
        phase = next
        ticks = 0
    }

    internal fun inRange(
        p: LocalPlayer,
        entity: LivingEntity,
        radius: Double,
        airborne: Boolean,
    ): Boolean {
        if (!airborne) {
            return entity.getBoundingBox().distanceToSqr(p.getEyePosition()) <= radius * radius
        }
        return entity.getY() <= p.getY() + 2 &&
            entity.position().subtract(p.position()).horizontalDistance() <= radius
    }

    internal fun movement(p: LocalPlayer): Vec3 {
        val delta: Vec3 = p.position().subtract(p.oldPosition())
        return if (p.onGround()) Vec3(delta.x, 0.0, delta.z) else delta
    }

    internal fun clear(p: LocalPlayer, from: Vec3, to: Vec3): Boolean {
        return p.level()
            .clip(ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.ANY, p))
            .getType() == HitResult.Type.MISS
    }

    context(plan: InventoryPlan)
    internal suspend fun projectile(p: LocalPlayer, slot: Int, rotation: Rotation): Boolean {
        val direction: Rotation = rotation.normalize()
        aim(direction)
        return useProjectile(p, slot, direction)
    }

    context(plan: InventoryPlan)
    internal suspend fun useProjectile(p: LocalPlayer, slot: Int, rotation: Rotation): Boolean {
        val hand =
            (if (slot == Inventory.SLOT_OFFHAND) HotbarItemSlot.OFFHAND else HotbarItemSlot.SLOT_0)
                .useHand
        val use: () -> Boolean = {
            useItem(hand, rotation.yaw, rotation.pitch, SwingMode.DO_NOT_HIDE) is
                InteractionResult.Success
        }
        return if (slot == Inventory.SLOT_OFFHAND) use() else withItem(p, slot, use)
    }

    internal fun canJumpAgain(p: LocalPlayer): Boolean {
        return autoMove &&
            !p.isShiftKeyDown() &&
            p.getDeltaMovement().horizontalDistanceSqr() <= 0.0004 &&
            !DirectionalInput(mc.options).isMoving &&
            Math.abs(p.getJumpPower() - LivingEntity.BASE_JUMP_POWER) < 0.001
    }

    internal fun move(event: MovementInputEvent) {
        val p = mc.player
        if (p == null) return
        if (jumpAt >= 0 && p.tickCount >= jumpAt) {
            if (p.onGround()) event.jump = true
            jumpAt = -1
        }
        if (!autoMove || event.directionalInput.isMoving || !valid(target) || event.sneak) return
        val pearlFollow: Boolean =
            phase == Phase.STRIKE_PEARL &&
                arrivalTick >= 0 &&
                ticks - arrivalTick <= PEARL_STRIKE_WINDOW &&
                inRange(p, checkNotNull(target), p.entityInteractionRange() + 1.5, false)
        if (
            phase != Phase.TRACK &&
                !pearlFollow &&
                !((phase == Phase.AIM || phase == Phase.LAUNCH) &&
                    !boostPending &&
                    wings(p) >= 0 &&
                    checkNotNull(target).position().subtract(p.position()).horizontalDistance() > 6)
        ) {
            return
        }

        if (
            rebound &&
                chain &&
                p.getDeltaMovement().y > 0 &&
                wantsAirPearl(
                    p,
                    checkNotNull(target).position().subtract(p.position()).horizontalDistance(),
                )
        ) {
            return
        }

        val offset: Vec3 =
            checkNotNull(target)
                .position()
                .add(checkNotNull(target).getDeltaMovement().scale(2.0))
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

    internal fun valid(e: LivingEntity?): Boolean {
        return e != null &&
            e.isAlive() &&
            !e.isRemoved() &&
            (!playersOnly || e is Player) &&
            targets.shouldAttack(e)
    }

    internal fun reset(p: LocalPlayer?) {
        queueChestRestore(p)
        glideUsed = false
        if (p != null && mc.gameMode != null) releaseHand(p)
        if (p != null && mc.gameMode != null) {
            if (
                axeSource >= 0 &&
                    (p.getInventory().getItem(axeHotbar).`is`(ItemTags.AXES) ||
                        p.getInventory().getItem(axeHotbar).isEmpty())
            ) {
                queueSwapRestore(p, axeSource, axeHotbar)
            }
            if (canRestoreMace(p)) queueSwapRestore(p, maceSource, maceHotbar)
            if (
                borrowed >= 0 &&
                    (if (borrowedWeapon.isEmpty()) {
                        p.getInventory().getItem(heldSlot).isEmpty()
                    } else {
                        p.getInventory().getItem(heldSlot).`is`(borrowedWeapon.getItem())
                    })
            ) {
                queueSwapRestore(p, borrowed, heldSlot)
            }
            if (original >= 0 && p.getInventory().getSelectedSlot() == heldSlot) select(p, original)
        }
        borrowedWeapon = ItemStack.EMPTY
        axeHotbar = -1
        axeSource = -1
        maceHotbar = -1
        maceSource = -1
        jumpAt = -1
        borrowed = -1
        heldSlot = -1
        original = -1
        target = null
        flight = null
        directPearl = false
        closeBoost = false
        arrivalTick = -1
        pearlTargetSample = null
        highFlight = false
        boostThrowAt = -1
        windLaunchTick = -1
        windImpactY = Double.POSITIVE_INFINITY
        followJump = null
        pearlEye = null
        observedPearl = null
        pearlVelocity = null
        chargeSlot = -1
        nextStab = 0
        boostPending = false
        chaseAtApex = false
        protectedFall = false
        airChargeThrown = false
        burstHit = false
        rebound = false
        lastAirEye = null
        enter(Phase.READY)
    }

    override fun onDisabled() {
        reset(mc.player)
    }
}
