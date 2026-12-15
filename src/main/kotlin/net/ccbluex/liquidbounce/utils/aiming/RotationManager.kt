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

import it.unimi.dsi.fastutil.objects.Reference2LongOpenHashMap
import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap
import net.ccbluex.liquidbounce.config.types.group.ValueGroup
import net.ccbluex.liquidbounce.config.types.list.Tagged
import net.ccbluex.liquidbounce.event.EventListener
import net.ccbluex.liquidbounce.event.EventManager
import net.ccbluex.liquidbounce.event.events.GameTickEvent
import net.ccbluex.liquidbounce.event.events.MouseRotationEvent
import net.ccbluex.liquidbounce.event.events.PacketEvent
import net.ccbluex.liquidbounce.event.events.PlayerVelocityStrafe
import net.ccbluex.liquidbounce.event.events.RotationUpdateEvent
import net.ccbluex.liquidbounce.event.events.WorldChangeEvent
import net.ccbluex.liquidbounce.event.events.WorldRenderEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.addon.AddonApi
import net.ccbluex.liquidbounce.features.module.modules.render.debug.debugGeometry
import net.ccbluex.liquidbounce.render.drawBox
import net.ccbluex.liquidbounce.render.drawLine
import net.ccbluex.liquidbounce.render.engine.type.Color4b
import net.ccbluex.liquidbounce.render.engine.type.Vec3f
import net.ccbluex.liquidbounce.render.renderEnvironment
import net.ccbluex.liquidbounce.utils.aiming.aim.PacketAim
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.aiming.data.Surface
import net.ccbluex.liquidbounce.utils.aiming.features.MovementCorrection
import net.ccbluex.liquidbounce.utils.aiming.features.SilentMovementKeys
import net.ccbluex.liquidbounce.utils.aiming.utils.RotationUtil
import net.ccbluex.liquidbounce.utils.aiming.utils.setRotation
import net.ccbluex.liquidbounce.utils.client.RequestHandler
import net.ccbluex.liquidbounce.utils.client.inGame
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
import net.ccbluex.liquidbounce.utils.math.fma
import net.ccbluex.liquidbounce.utils.math.toVec3f
import net.minecraft.client.gui.screens.inventory.ContainerScreen
import net.minecraft.util.Mth
import net.minecraft.world.entity.Entity
import net.minecraft.world.phys.AABB

object RotationManager : ValueGroup("RotationManager"), EventListener {

    @AddonApi
    fun interface Watcher {
        fun onGoing(going: Rotation)
    }

    private val rotationTargetHandler = RequestHandler<RotationTarget>()
    internal val looks = Looks()

    private val serverTracker = ServerRotationTracker()
    private val packetBurst = PacketRotationBurst(serverTracker, looks)
    private val stepper = RotationStepper()
    private val debug = RotationDebug(this)

    private val requests = ArrayList<RotationTarget>()
    private val asks = Reference2LongOpenHashMap<EventListener>().apply { defaultReturnValue(Long.MIN_VALUE) }
    private var tickCount = 0L
    private val watchers = Reference2ObjectOpenHashMap<RotationTarget, Watcher>()
    private val due = ArrayList<Watcher>()
    private var going: Rotation? = null

    @Suppress("unused")
    private val lifecycleListener = object : EventListener {
        private val worldChangeHandler = handler<WorldChangeEvent> {
            rotationTargetHandler.clear()
            requests.clear()
            packetBurst.clear()
            asks.clear()
            debug.clear()
            SilentMovementKeys.reset()
            stepper.reset()
            tickCount = 0L
            watchers.clear()
            going = null
            previousRotationTarget = null
            currentRotation = null
            lastRotation = null
            lastModelRotation = null
            serverTracker.reset()
        }
    }

    val activeRotationTarget: RotationTarget?
        get() = rotationTargetHandler.getActiveRequestValue() ?: previousRotationTarget
    internal var previousRotationTarget: RotationTarget? = null
        private set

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

    var lastRotation: Rotation? = null
        private set

    private var lastModelRotation: Rotation? = null

    @AddonApi
    val serverRotation: Rotation
        get() = serverTracker.serverRotation

    val actualServerRotation: Rotation
        get() = serverTracker.actualServerRotation

    val movementYaw: Float
        get() = movementYawFor(
            playerYaw = player.yRot,
            managedYaw = currentRotation?.yaw ?: Float.NaN,
            movementCorrection = activeRotationTarget?.movementCorrection,
        )

    private val isAllowedToUpdate: Boolean
        get() = !CombatManager.shouldPauseRotation

    @AddonApi
    @Suppress("LongParameterList")
    fun setRotationTarget(
        rotation: Rotation,
        considerInventory: Boolean = true,
        valueGroup: RotationsValueGroup,
        priority: Priority,
        provider: EventListener,
        surface: Surface? = null,
    ) {
        setRotationTarget(
            valueGroup.toRotationTarget(rotation, considerInventory = considerInventory, surface = surface),
            priority,
            provider,
        )
    }

    @AddonApi
    fun setRotationTarget(plan: RotationTarget, priority: Priority, provider: EventListener) =
        setRotationTarget(plan, priority.priority, provider)

    @AddonApi
    fun setRotationTarget(
        plan: RotationTarget,
        priority: Priority,
        provider: EventListener,
        onGoing: Watcher,
    ) {
        setRotationTarget(plan, priority.priority, provider)
        watchers[plan] = onGoing
    }

    @AddonApi
    fun setRotationTarget(plan: RotationTarget, priority: Int, provider: EventListener) {
        if (!isAllowedToUpdate) {
            return
        }

        val pause = tickCount - asks.put(provider, tickCount)
        if (!stepper.isTurning(currentRotation ?: player.rotation, plan)) {
            return
        }

        if (plan.aim is PacketAim) {
            packetBurst.add(plan)
            return
        }

        val hold = if (plan.movementCorrection == MovementCorrection.CHANGE_LOOK) 1 else holdAfter(pause)
        rotationTargetHandler.request(RequestHandler.Request(hold, priority, provider, plan))
        debug.record(provider, plan, priority, tickCount + hold)
    }

    fun isRotatingAllowed(rotationTarget: RotationTarget): Boolean {
        if (!isAllowedToUpdate) {
            return false
        }

        if (rotationTarget.considerInventory &&
            (InventoryManager.isInventoryOpen || mc.gui.screen() is ContainerScreen)
        ) {
            return false
        }

        return true
    }

    fun update() {
        lastModelRotation = currentRotation
        going = null
        rotationTargetHandler.activeRequestValues(requests)
        val lead = requests.firstOrNull()
        val target = lead ?: previousRotationTarget

        if (target != null && (lead != null || currentRotation != null) && isRotatingAllowed(target)) {
            if (lead == null && target.movementCorrection == MovementCorrection.CHANGE_LOOK) {
                stepper.release(currentRotation)
                currentRotation = null
                previousRotationTarget = null
            } else {
                val next = stepper.step(currentRotation, target, lead, requests)
                currentRotation = next
                if (next == null) {
                    previousRotationTarget = null
                } else {
                    debug.report(target, lead, previousRotationTarget, next, tickCount)
                    previousRotationTarget = target
                    looks.offer(next, requests)
                    going = next
                }
            }
        } else {
            stepper.clearAim()
        }
        if (going == null) {
            debugGeometry("View") { null }
        }

        rotationTargetHandler.tick()
        tickCount++
        stepper.recordCamera(player.rotation)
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

        this.currentRotation = adjustRotation(currentRotation)
        this.lastRotation = adjustRotation(lastRotation)
        lastModelRotation = lastModelRotation?.let(::adjustRotation)
    }

    fun rotationMatchesPreviousRotation(): Boolean {
        val player = mc.player ?: return false

        currentRotation?.let {
            return it == lastRotation
        }

        return player.rotation == player.lastRotation
    }

    @Suppress("unused")
    private val velocityHandler = handler<PlayerVelocityStrafe>(priority = MODEL_STATE) { event ->
        val correction = activeRotationTarget?.movementCorrection
        if (correction != null && correction != MovementCorrection.OFF) {
            val rotation = currentRotation ?: return@handler

            event.velocity = Entity.getInputVector(
                event.movementInput,
                event.speed,
                rotation.yaw,
            )
        }
    }

    @Suppress("unused")
    private val gameTickHandler = handler<GameTickEvent>(priority = FIRST_PRIORITY) {
        EventManager.callEvent(RotationUpdateEvent)
        looks.request(::setRotationTarget)
        update()
    }

    @Suppress("unused")
    private val lookHandler = handler<GameTickEvent>(priority = (FIRST_PRIORITY - 1).toShort()) {
        looks.settle()
        requests.mapNotNullTo(due) { watchers.remove(it) }
        try {
            going?.let { going -> due.forEach { it.onGoing(going) } }
            packetBurst.flush(watchers, ::isRotatingAllowed) { currentRotation }
        } finally {
            watchers.clear()
            due.clear()
        }
    }

    @Suppress("unused")
    val packetHandler = handler<PacketEvent>(priority = EventPriorityConvention.READ_FINAL_STATE) { event ->
        serverTracker.onPacket(event)
    }

    private val bodyPart by multiEnumChoice("BodyPart", BodyPart.entries)

    @Suppress("unused")
    enum class BodyPart(override val tag: String) : Tagged {
        HEAD("Head"),
        BODY("Body");
    }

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

    private val vectorLine by color("VectorLine", Color4b.WHITE.with(a = 0))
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

internal fun movementYawFor(
    playerYaw: Float,
    managedYaw: Float,
    movementCorrection: MovementCorrection?,
): Float = if (managedYaw.isFinite() && movementCorrection != null && movementCorrection != MovementCorrection.OFF) {
    managedYaw
} else {
    playerYaw
}

internal fun holdAfter(pause: Long) = if (pause in 2L..20L) pause.toInt() + 1 else 1
