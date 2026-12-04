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
package net.ccbluex.liquidbounce.utils.aiming

import net.ccbluex.liquidbounce.config.types.group.ValueGroup
import net.ccbluex.liquidbounce.config.types.list.Tagged
import net.ccbluex.liquidbounce.event.EventListener
import net.ccbluex.liquidbounce.event.EventManager
import net.ccbluex.liquidbounce.event.events.GameTickEvent
import net.ccbluex.liquidbounce.event.events.MouseRotationEvent
import net.ccbluex.liquidbounce.event.events.PacketEvent
import net.ccbluex.liquidbounce.event.events.PlayerVelocityStrafe
import net.ccbluex.liquidbounce.event.events.RotationUpdateEvent
import net.ccbluex.liquidbounce.event.events.TransferOrigin
import net.ccbluex.liquidbounce.event.events.WorldChangeEvent
import net.ccbluex.liquidbounce.event.events.WorldRenderEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.addon.AddonApi
import net.ccbluex.liquidbounce.features.blink.BlinkManager
import net.ccbluex.liquidbounce.features.module.modules.combat.backtrack.ModuleBacktrack
import net.ccbluex.liquidbounce.features.module.modules.movement.ModuleFreeze
import net.ccbluex.liquidbounce.render.drawBox
import net.ccbluex.liquidbounce.render.drawLine
import net.ccbluex.liquidbounce.render.engine.type.Color4b
import net.ccbluex.liquidbounce.render.engine.type.Vec3f
import net.ccbluex.liquidbounce.render.renderEnvironment
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.aiming.data.normalizeWithGcd
import net.ccbluex.liquidbounce.utils.aiming.features.MovementCorrection
import net.ccbluex.liquidbounce.utils.aiming.utils.RotationUtil
import net.ccbluex.liquidbounce.utils.aiming.utils.setRotation
import net.ccbluex.liquidbounce.utils.aiming.utils.withFixedYaw
import net.ccbluex.liquidbounce.utils.client.RequestHandler
import net.ccbluex.liquidbounce.utils.client.RestrictedSingleUseAction
import net.ccbluex.liquidbounce.utils.client.inGame
import net.ccbluex.liquidbounce.utils.client.isBedrockConnection
import net.ccbluex.liquidbounce.utils.client.mc
import net.ccbluex.liquidbounce.utils.client.player
import net.ccbluex.liquidbounce.utils.combat.CombatManager
import net.ccbluex.liquidbounce.utils.entity.lastRotation
import net.ccbluex.liquidbounce.utils.entity.rotation
import net.ccbluex.liquidbounce.utils.inventory.InventoryManager
import net.ccbluex.liquidbounce.utils.kotlin.EventPriorityConvention
import net.ccbluex.liquidbounce.utils.kotlin.EventPriorityConvention.FIRST_PRIORITY
import net.ccbluex.liquidbounce.utils.kotlin.EventPriorityConvention.MODEL_STATE
import net.ccbluex.liquidbounce.utils.kotlin.Priority
import net.ccbluex.liquidbounce.utils.math.sq
import net.ccbluex.liquidbounce.utils.math.toVec3f
import net.minecraft.client.gui.screens.inventory.ContainerScreen
import net.minecraft.client.player.LocalPlayer
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket
import net.minecraft.network.protocol.game.ClientboundPlayerRotationPacket
import net.minecraft.network.protocol.game.ServerboundClientTickEndPacket
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket
import net.minecraft.network.protocol.game.ServerboundUseItemPacket
import net.minecraft.util.Mth
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.Relative
import net.minecraft.world.phys.AABB

private const val MAX_BDS_RESET_STALL_TICKS = 3
private const val BDS_RESET_PROGRESS_EPSILON = 1.0E-6f

/**
 * A rotation manager. Will also actively affect our F5 model.
 */
@Suppress("TooManyFunctions")
object RotationManager : ValueGroup("RotationManager"), EventListener {

    private val activeRequest
        get() = rotationTargetHandler.getActiveRequest()

    /**
     * Our final target rotation. This rotation is only used to define our current rotation.
     */
    private val rotationTarget
        get() = activeRequest?.value
    private val rotationTargetHandler = RequestHandler<RotationTarget>()

    @Suppress("unused")
    private val lifecycleListener = object : EventListener {
        private val worldChangeHandler = handler<WorldChangeEvent> { reset() }
    }

    val activeRotationTarget: RotationTarget?
        get() = when {
            bdsViewRotation != null && rotationTarget?.usesBdsMovementCorrection != true ->
                previousRotationTarget ?: rotationTarget
            currentRotation != null && rotationTarget?.usesBdsMovementCorrection == true ->
                previousRotationTarget ?: rotationTarget
            else -> rotationTarget ?: previousRotationTarget
        }
    internal var previousRotationTarget: RotationTarget? = null
        private set

    /**
     * The rotation we want to aim at. This DOES NOT mean that the server already received this rotation.
     */
    @AddonApi
    var currentRotation: Rotation? = null
        private set(value) {
            lastRotation = if (value == null) {
                null
            } else {
                field ?: mc.player?.rotation ?: Rotation.ZERO
            }

            field = value
        }

    // Used for rotation interpolation
    var lastRotation: Rotation? = null
        private set

    private class BdsView(
        val player: LocalPlayer,
        var rotation: Rotation,
        var provider: EventListener?,
        var stalledResetTicks: Int = 0,
    )

    private var bdsView: BdsView? = null

    val bdsViewRotation: Rotation?
        get() = bdsView?.takeIf { it.player === mc.player }?.rotation

    @Volatile
    internal var bdsCompletedFrameRotation: Rotation? = null
        private set

    @Volatile
    private var lastSentMovementRotation: Rotation? = null

    fun turnBdsView(cursorDeltaX: Double, cursorDeltaY: Double): Boolean {
        val view = bdsView?.takeIf { it.player === mc.player } ?: return false
        if (cursorDeltaX == 0.0 && cursorDeltaY == 0.0) return true
        val updated = RotationUtil.applyMouseTurnDelta(view.rotation, cursorDeltaX, cursorDeltaY)
        if (updated.yaw != view.rotation.yaw || updated.pitch != view.rotation.pitch) {
            view.rotation = updated
            view.stalledResetTicks = 0
        }
        return true
    }

    private fun isZeroRelativeRotation(
        yaw: Float,
        pitch: Float,
        relativeYaw: Boolean,
        relativePitch: Boolean,
    ): Boolean = relativeYaw && relativePitch && yaw == 0f && pitch == 0f

    fun onServerRotationApplied(
        yaw: Float,
        pitch: Float,
        relativeYaw: Boolean,
        relativePitch: Boolean,
        syncView: Boolean,
    ) {
        if (isZeroRelativeRotation(yaw, pitch, relativeYaw, relativePitch)) return
        bdsCompletedFrameRotation = null
        lastSentMovementRotation = when {
            !relativeYaw && !relativePitch -> serverboundRotation(yaw, pitch.coerceIn(-90f, 90f))
            else -> lastSentMovementRotation?.let { base ->
                serverboundRotation(
                    yaw = if (relativeYaw) base.yaw + yaw else yaw,
                    pitch = (if (relativePitch) base.pitch + pitch else pitch).coerceIn(-90f, 90f),
                )
            }
        }
        val currentPlayer = mc.player ?: return
        if (syncView) {
            bdsView?.takeIf { it.player === currentPlayer }?.let { view ->
                view.rotation = applyRelativeServerRotation(
                    current = view.rotation,
                    yaw = yaw,
                    pitch = pitch,
                    relativeYaw = relativeYaw,
                    relativePitch = relativePitch,
                )
                view.stalledResetTicks = 0
                lastRotation = currentPlayer.rotation
            }
        }
    }

    // currentRotation of the previous tick. Unlike lastRotation it outlives a reset by one tick, so the
    // F5 model turns back to the vanilla rotation instead of snapping to it.
    private var lastModelRotation: Rotation? = null

    private val fakeLagging
        get() = BlinkManager.isLagging || ModuleBacktrack.isLagging()

    private val freezing
        get() = ModuleFreeze.running

    @AddonApi
    val serverRotation: Rotation
        get() = if (fakeLagging || freezing) theoreticalServerRotation else actualServerRotation

    /**
     * Yaw used by [net.minecraft.world.entity.Entity.moveRelative] after movement correction.
     */
    val movementYaw: Float
        get() = resolveMovementYaw(
            playerYaw = player.yRot,
            managedYaw = currentRotation?.yaw ?: Float.NaN,
            movementCorrection = activeRotationTarget?.movementCorrection,
        )

    /**
     * The rotation that was already sent to the server and is currently active.
     * The value is not being written by the packets, but we gather the Rotation from the last yaw and pitch variables
     * from our player instance handled by the sendMovementPackets() function.
     */
    var actualServerRotation = Rotation.ZERO
        private set

    private var theoreticalServerRotation = Rotation.ZERO

    private fun reset() {
        rotationTargetHandler.clear()
        previousRotationTarget = null
        currentRotation = null
        lastRotation = null
        lastModelRotation = null
        bdsView = null
        bdsCompletedFrameRotation = null
        lastSentMovementRotation = null
        actualServerRotation = Rotation.ZERO
        theoreticalServerRotation = Rotation.ZERO
    }

    /**
     * Applies the rotation normalization performed by the vanilla server for rotation-bearing
     * movement and item-use packets.
     *
     * @see net.minecraft.server.network.ServerGamePacketListenerImpl.handleMovePlayer
     * @see net.minecraft.server.network.ServerGamePacketListenerImpl.handleUseItem
     */
    private fun serverboundRotation(yaw: Float, pitch: Float) = Rotation(
        yaw = Mth.wrapDegrees(yaw),
        pitch = Mth.wrapDegrees(pitch).coerceIn(-90f, 90f),
        isNormalized = true
    )

    /**
     * Resolves the relative rotation flags used by vanilla player position and rotation updates.
     *
     * @see net.minecraft.world.entity.PositionMoveRotation.calculateAbsolute
     * @see net.minecraft.world.entity.Entity.forceSetRotation
     */
    private fun clientboundRotation(
        yaw: Float,
        pitch: Float,
        relativeYaw: Boolean,
        relativePitch: Boolean
    ) = Rotation(
        yaw = yaw + if (relativeYaw) actualServerRotation.yaw else 0f,
        pitch = (pitch + if (relativePitch) actualServerRotation.pitch else 0f).coerceIn(-90f, 90f),
        isNormalized = true
    )

    private fun isBdsUnavailable(): Boolean =
        mc.player?.let { it.isPassenger || it.isSleeping || it.isDeadOrDying } == true

    @AddonApi
    @Suppress("LongParameterList")
    fun setRotationTarget(
        rotation: Rotation,
        considerInventory: Boolean = true,
        valueGroup: RotationsValueGroup,
        priority: Priority,
        provider: EventListener,
        whenReached: RestrictedSingleUseAction? = null
    ) {
        setRotationTarget(valueGroup.toRotationTarget(
            rotation, considerInventory = considerInventory, whenReached = whenReached
        ), priority, provider)
    }

    @AddonApi
    fun setRotationTarget(plan: RotationTarget, priority: Priority, provider: EventListener) =
        setRotationTarget(plan, priority.priority, provider)

    @AddonApi
    fun setRotationTarget(plan: RotationTarget, priority: Int, provider: EventListener) {
        if (!allowedToUpdate()) {
            return
        }
        if (plan.usesBdsMovementCorrection && isBdsUnavailable()) {
            return
        }

        rotationTargetHandler.request(
            RequestHandler.Request(
                if (plan.movementCorrection == MovementCorrection.CHANGE_LOOK) 1 else plan.ticksUntilReset,
                priority,
                provider,
                plan
            )
        )
    }

    /**
     * Checks if the rotation is allowed to be updated
     */
    fun isRotatingAllowed(rotationTarget: RotationTarget): Boolean {
        if (!allowedToUpdate()) {
            return false
        }

        if (rotationTarget.considerInventory) {
            if (InventoryManager.isInventoryOpen || mc.gui.screen() is ContainerScreen) {
                return false
            }
        }

        return true
    }

    private fun restoreBdsView(view: BdsView, clearOldRot: Boolean) {
        val restoredYaw = RotationUtil.continuousYaw(view.player.yRot, view.rotation.yaw)
        view.player.setRotation(Rotation(restoredYaw, view.rotation.pitch, isNormalized = true))
        if (clearOldRot) {
            view.player.setOldRot()
        }
    }

    private fun clearUnavailableBdsView(view: BdsView?) {
        bdsView = null
        bdsCompletedFrameRotation = null
        if (previousRotationTarget?.usesBdsMovementCorrection == true) {
            previousRotationTarget = null
        }
        if (view != null) {
            lastRotation = null
            if (!player.isDeadOrDying) {
                restoreBdsView(view, clearOldRot = false)
            }
        }
    }

    private fun handoffBdsToManaged(view: BdsView, rotationTarget: RotationTarget): Boolean {
        if (!isRotatingAllowed(rotationTarget)) {
            rotationTargetHandler.tick()
            return false
        }

        val prevAim = player.rotation
        bdsView = null
        bdsCompletedFrameRotation = null
        restoreBdsView(view, clearOldRot = true)
        currentRotation = prevAim
        return true
    }

    internal fun clearBdsRotation(owner: EventListener) {
        rotationTargetHandler.removeIf { it.provider.isOwnedBy(owner) && it.value.usesBdsMovementCorrection }
        val view = bdsView?.takeIf { it.provider?.isOwnedBy(owner) == true } ?: return
        if (rotationTarget != null) {
            return
        }
        clearUnavailableBdsView(view.takeIf { it.player === mc.player })
    }

    private fun handleBdsUpdate(activeRequest: RequestHandler.Request<RotationTarget>?): Boolean {
        val rotationTarget = activeRequest?.value
        val view = bdsView?.takeIf { it.player === mc.player }
        if (bdsView != null && view == null) {
            bdsView = null
            bdsCompletedFrameRotation = null
            if (previousRotationTarget?.usesBdsMovementCorrection == true) {
                previousRotationTarget = null
            }
        }

        val cannotUseBds = isBdsUnavailable()
        if (rotationTarget != null && !rotationTarget.usesBdsMovementCorrection) {
            return if (view != null && !cannotUseBds) {
                !handoffBdsToManaged(view, rotationTarget)
            } else {
                if (view != null) {
                    clearUnavailableBdsView(view)
                }
                false
            }
        }

        val activeBdsTarget = rotationTarget
            ?: previousRotationTarget?.takeIf { it.usesBdsMovementCorrection && view != null }
            ?: return false

        when {
            cannotUseBds -> clearUnavailableBdsView(view)
            isRotatingAllowed(activeBdsTarget) -> stepBdsRotation(
                rotationTarget = rotationTarget,
                provider = activeRequest?.provider,
                activeBdsTarget = activeBdsTarget,
                view = view,
                isResetting = rotationTarget == null,
            )
        }

        rotationTargetHandler.tick()
        return true
    }

    private fun stepBdsRotation(
        rotationTarget: RotationTarget?,
        provider: EventListener?,
        activeBdsTarget: RotationTarget,
        view: BdsView?,
        isResetting: Boolean,
    ) {
        // StackAnvil reads the player's look during physics and when sending the completed movement frame.
        val previousManaged = currentRotation
        if (previousManaged != null) {
            currentRotation = null
        }

        val activeView = view?.also {
            if (provider != null) {
                it.provider = provider
            }
        } ?: BdsView(player, player.rotation, provider).also { bdsView = it }
        val fromRotation = previousManaged ?: player.rotation
        if (previousManaged != null) {
            player.yRot = previousManaged.yaw
            player.xRot = previousManaged.pitch
        }

        val rawNext = if (!isResetting) {
            activeBdsTarget.towards(fromRotation, isResetting = false)
        } else {
            activeBdsTarget.towardsResetTarget(fromRotation, activeView.rotation)
        }
        val normalized = rawNext.normalizeWithGcd(fromRotation, RotationUtil.bdsGcd)
        val remainingDistSqr = normalized.rotationDeltaLengthSqrTo(activeView.rotation)
        val previousDistSqr = fromRotation.rotationDeltaLengthSqrTo(activeView.rotation)
        val resetStalled = if (isResetting && remainingDistSqr >= previousDistSqr - BDS_RESET_PROGRESS_EPSILON) {
            ++activeView.stalledResetTicks >= MAX_BDS_RESET_STALL_TICKS
        } else {
            activeView.stalledResetTicks = 0
            false
        }

        if (isResetting && (activeBdsTarget.processors.isEmpty() ||
                remainingDistSqr <= activeBdsTarget.resetThreshold.sq() || resetStalled)) {
            val finalYaw = RotationUtil.continuousYaw(fromRotation.yaw, activeView.rotation.yaw)
            player.setRotation(Rotation(finalYaw, activeView.rotation.pitch, isNormalized = true))
            bdsView = null
            previousRotationTarget = null
            lastRotation = null
        } else {
            player.setRotation(normalized)
            lastRotation = fromRotation
            previousRotationTarget = activeBdsTarget
            rotationTarget?.whenReached?.invoke()
        }
    }

    /**
     * Update current rotation to a new rotation step
     */
    @Suppress("CognitiveComplexMethod", "NestedBlockDepth")
    fun update() {
        lastModelRotation = currentRotation
        if (isBdsUnavailable()) {
            rotationTargetHandler.removeIf { it.value.usesBdsMovementCorrection }
        }
        val activeRequest = this.activeRequest
        if (handleBdsUpdate(activeRequest)) {
            return
        }

        val rotationTarget = activeRequest?.value

        val activeRotationTarget = rotationTarget ?: previousRotationTarget
        if (activeRotationTarget == null) {
            lastRotation = null
            return
        }
        val playerRotation = player.rotation

        // Prevents any rotation changes when inventory is opened
        if (isRotatingAllowed(activeRotationTarget)) {
            val fromRotation = currentRotation ?: playerRotation
            val rotation = activeRotationTarget.towards(fromRotation, rotationTarget == null)
                // After generating the next rotation, we need to normalize it
                .normalize()

            val diffSqr = rotation.rotationDeltaLengthSqrTo(playerRotation)

            if (rotationTarget == null && (activeRotationTarget.movementCorrection == MovementCorrection.CHANGE_LOOK
                    || activeRotationTarget.processors.isEmpty()
                    || diffSqr <= activeRotationTarget.resetThreshold.sq())) {
                currentRotation?.let { currentRotation ->
                    player.yRot = player.withFixedYaw(currentRotation)
                    player.yBob = player.yRot
                    player.yBobO = player.yRot
                }

                currentRotation = null
                previousRotationTarget = null
            } else {
                currentRotation = rotation
                previousRotationTarget = activeRotationTarget

                rotationTarget?.whenReached?.invoke()
            }
        }

        // Update reset ticks
        rotationTargetHandler.tick()
    }

    fun applyChangeLookRotation(partialTicks: Float) {
        val activeRotationTarget = this.activeRotationTarget ?: return

        if (isRotatingAllowed(activeRotationTarget)
            && activeRotationTarget.movementCorrection == MovementCorrection.CHANGE_LOOK) {
            val currentRotation = currentRotation ?: return
            val lastRotation = lastRotation ?: currentRotation

            player.setRotation(lastRotation.interpolateTo(currentRotation, partialTicks))
        }
    }

    @Suppress("unused")
    private val mouseMovement = handler<MouseRotationEvent> { event ->
        val activeRotationTarget = this.activeRotationTarget ?: return@handler
        if (!isRotatingAllowed(activeRotationTarget) ||
            activeRotationTarget.movementCorrection != MovementCorrection.CHANGE_LOOK) {
            return@handler
        }

        fun adjustRotation(rotation: Rotation): Rotation =
            RotationUtil.applyMouseTurnDelta(rotation, event.cursorDeltaX, event.cursorDeltaY)

        val currentRotation = currentRotation ?: return@handler
        val lastRotation = lastRotation ?: currentRotation

        // The setter would move lastRotation onto the old currentRotation, so shift both ends instead
        this.currentRotation = adjustRotation(currentRotation)
        this.lastRotation = adjustRotation(lastRotation)
        lastModelRotation = lastModelRotation?.let(::adjustRotation)
    }

    /**
     * Checks if it should update the server-side rotations
     */
    private fun allowedToUpdate() = !CombatManager.shouldPauseRotation

    fun rotationMatchesPreviousRotation(): Boolean {
        val player = mc.player ?: return false

        currentRotation?.let {
            return it == lastRotation
        }

        return player.rotation == player.lastRotation
    }

    @Suppress("unused")
    private val velocityHandler = handler<PlayerVelocityStrafe>(priority = MODEL_STATE) { event ->
        if (activeRotationTarget?.movementCorrection != MovementCorrection.OFF) {
            val rotation = currentRotation ?: return@handler

            event.velocity = Entity.getInputVector(
                event.movementInput,
                event.speed,
                rotation.yaw
            )
        }
    }

    @Suppress("unused")
    private val gameTickHandler = handler<GameTickEvent>(
        priority = FIRST_PRIORITY
    ) { event ->
        EventManager.callEvent(RotationUpdateEvent)
        update()
    }

    private fun clearCompletedFrameIfNonZero(
        event: PacketEvent,
        yaw: Float,
        pitch: Float,
        relativeYaw: Boolean,
        relativePitch: Boolean,
    ) {
        if (event.origin == TransferOrigin.INCOMING &&
            !isZeroRelativeRotation(yaw, pitch, relativeYaw, relativePitch)
        ) {
            bdsCompletedFrameRotation = null
        }
    }

    private fun updateBdsCompletedFrame(event: PacketEvent) {
        when (val packet = event.packet) {
            is ServerboundMovePlayerPacket -> if (
                event.origin == TransferOrigin.OUTGOING && !event.isCancelled && packet.hasRot && isBedrockConnection
            ) {
                lastSentMovementRotation = serverboundRotation(packet.yRot, packet.xRot)
            }
            is ServerboundClientTickEndPacket -> if (
                event.origin == TransferOrigin.OUTGOING && !event.isCancelled && isBedrockConnection
            ) {
                bdsCompletedFrameRotation = lastSentMovementRotation.takeIf {
                    currentRotation == null && mc.player?.isDeadOrDying == false
                }
            }
            is ClientboundPlayerPositionPacket -> if (isBedrockConnection) {
                clearCompletedFrameIfNonZero(
                    event = event,
                    yaw = packet.change.yRot,
                    pitch = packet.change.xRot,
                    relativeYaw = Relative.Y_ROT in packet.relatives,
                    relativePitch = Relative.X_ROT in packet.relatives,
                )
            }
            is ClientboundPlayerRotationPacket -> if (isBedrockConnection) {
                clearCompletedFrameIfNonZero(
                    event = event,
                    yaw = packet.yRot,
                    pitch = packet.xRot,
                    relativeYaw = packet.relativeY,
                    relativePitch = packet.relativeX,
                )
            }
        }
    }

    /**
     * Track rotation changes
     *
     * We cannot only rely on player.lastYaw and player.lastPitch because
     * sometimes we update the rotation off chain (e.g. on interactItem)
     * and the player.lastYaw and player.lastPitch are not updated.
     */
    @Suppress("unused")
    val packetHandler = handler<PacketEvent>(
        priority = EventPriorityConvention.READ_FINAL_STATE
    ) { event ->
        updateBdsCompletedFrame(event)
        val rotation = when (val packet = event.packet) {
            is ServerboundMovePlayerPacket -> {
                // If we are not changing the look, we don't need to update the rotation
                if (!packet.hasRot) {
                    return@handler
                }

                serverboundRotation(packet.yRot, packet.xRot)
            }
            is ClientboundPlayerPositionPacket -> clientboundRotation(
                packet.change.yRot,
                packet.change.xRot,
                Relative.Y_ROT in packet.relatives,
                Relative.X_ROT in packet.relatives,
            )
            is ClientboundPlayerRotationPacket -> clientboundRotation(
                packet.yRot,
                packet.xRot,
                packet.relativeY,
                packet.relativeX,
            )
            is ServerboundUseItemPacket -> serverboundRotation(packet.yRot, packet.xRot)
            else -> return@handler
        }

        // Incoming corrections already changed the server-side player before they were sent. For
        // outgoing packets, only packets that pass the event pipeline can affect the server.
        if (event.origin == TransferOrigin.INCOMING || !event.isCancelled) {
            actualServerRotation = rotation
        }
        theoreticalServerRotation = rotation
    }

    /**
     * It overwrites the body part's yaw and rotation, so the F5 view model looks
     * at the [RotationManager.currentRotation].
     */
    private val bodyPart by multiEnumChoice("BodyPart", BodyPart.entries)

    @Suppress("unused")
    enum class BodyPart(
        override val tag: String,
    ) : Tagged {
        HEAD("Head"),
        BODY("Body");
    }

    /**
     * Yaw of [part] on the F5 model. Blends from or to [vanillaYaw] on the tick a rotation starts or ends.
     */
    fun modelYaw(part: BodyPart, partialTicks: Float, vanillaYaw: Float): Float {
        if (part !in bodyPart) {
            return vanillaYaw
        }

        val from = lastModelRotation?.yaw ?: vanillaYaw
        val to = currentRotation?.yaw ?: vanillaYaw
        return Mth.rotLerp(partialTicks, from, to)
    }

    fun modelPitch(partialTicks: Float, vanillaPitch: Float): Float {
        if (BodyPart.HEAD !in bodyPart) {
            return vanillaPitch
        }

        val from = lastModelRotation?.pitch ?: vanillaPitch
        val to = currentRotation?.pitch ?: vanillaPitch
        return Mth.lerp(partialTicks, from, to)
    }

    /**
     * Draws a tracer line to the point we aim at.
     */
    private val vectorLine by color("VectorLine", Color4b.WHITE.with(a = 0)) // alpha 0 means OFF

    /**
     * Draws a dot at the point we aim at.
     */
    private val vectorDot by color("VectorDot", Color4b(0x00, 0x80, 0xFF, 0x00))

    @Suppress("unused")
    private val renderHandler = handler<WorldRenderEvent> { event ->
        val drawVectorLine = vectorLine.a > 0
        val drawVectorDot = vectorDot.a > 0

        if (drawVectorLine || drawVectorDot) {
            val currentRotation = currentRotation ?: return@handler
            val previousRotation = lastRotation ?: currentRotation

            val interpolatedRotationVec = previousRotation.directionVector
                .lerp(currentRotation.directionVector, event.partialTicks.toDouble())
                .toVec3f()

            val eyeVector = Vec3f.eyeVector(event.camera)

            event.renderEnvironment {
                val vector = eyeVector.fma(100f, interpolatedRotationVec)
                if (drawVectorLine) {
                    drawLine(eyeVector, vector, vectorLine.argb)
                }

                if (drawVectorDot) {
                    drawBox(AABB.ofSize(vector.toVec3d(), 2.5, 2.5, 2.5), vectorDot)
                }
            }
        }
    }

    override val running: Boolean
        get() = inGame

}

private tailrec fun EventListener.isOwnedBy(owner: EventListener): Boolean {
    if (this === owner) return true
    val parent = parent() ?: return false
    return parent.isOwnedBy(owner)
}

internal fun resolveMovementYaw(
    playerYaw: Float,
    managedYaw: Float,
    movementCorrection: MovementCorrection?,
): Float = if (managedYaw.isFinite() && movementCorrection != null && movementCorrection != MovementCorrection.OFF) {
    managedYaw
} else {
    playerYaw
}

internal fun applyRelativeServerRotation(
    current: Rotation,
    yaw: Float,
    pitch: Float,
    relativeYaw: Boolean,
    relativePitch: Boolean,
): Rotation = Rotation(
    yaw = if (relativeYaw) current.yaw + yaw else RotationUtil.continuousYaw(current.yaw, yaw),
    pitch = (pitch + if (relativePitch) current.pitch else 0f).coerceIn(-90f, 90f),
    isNormalized = true,
)
