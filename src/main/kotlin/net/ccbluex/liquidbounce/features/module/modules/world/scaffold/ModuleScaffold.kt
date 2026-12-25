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
package net.ccbluex.liquidbounce.features.module.modules.world.scaffold

import net.ccbluex.liquidbounce.config.types.group.Mode
import net.ccbluex.liquidbounce.config.types.list.Tagged
import net.ccbluex.liquidbounce.event.EventListener
import net.ccbluex.liquidbounce.event.EventManager
import net.ccbluex.liquidbounce.event.events.BlockCountChangeEvent
import net.ccbluex.liquidbounce.event.events.GameTickEvent
import net.ccbluex.liquidbounce.event.events.MovementInputEvent
import net.ccbluex.liquidbounce.event.events.PlayerTickEvent
import net.ccbluex.liquidbounce.event.events.RotationUpdateEvent
import net.ccbluex.liquidbounce.event.events.WorldChangeEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.features.module.modules.movement.ModuleSafeWalk
import net.ccbluex.liquidbounce.features.module.modules.player.nofall.modes.NoFallBlink
import net.ccbluex.liquidbounce.features.module.modules.render.debug.debugParameter
import net.ccbluex.liquidbounce.features.module.modules.world.ModuleClutch
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.ModuleScaffold.ScaffoldRotationValueGroup.considerInventory
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.ScaffoldBlockItemSelection.isValidBlock
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.bridging.ScaffoldBridging
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.bridging.ScaffoldBridgingAndromeda
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.bridging.ScaffoldBridgingBackward
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.bridging.ScaffoldBridgingBreezily
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.bridging.ScaffoldBridgingForward
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.bridging.ScaffoldBridgingGodBridge
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.bridging.ScaffoldBridgingTelly
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.features.ScaffoldAccelerationFeature
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.features.ScaffoldAutoBlockFeature
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.features.ScaffoldBlinkFeature
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.features.ScaffoldDownFeature
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.features.ScaffoldJumpStrafe
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.features.ScaffoldMovementPrediction
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.features.ScaffoldSimulatePlacementFeature
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.features.ScaffoldSpeedLimiterFeature
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.features.ScaffoldSprintControlFeature
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.features.ScaffoldStabilizeMovementFeature
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.features.ScaffoldStrafeFeature
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.tower.ScaffoldTowerHypixel
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.tower.ScaffoldTowerKarhu
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.tower.ScaffoldTowerMotion
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.tower.ScaffoldTowerNone
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.tower.ScaffoldTowerPulldown
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.tower.ScaffoldTowerVulcan
import net.ccbluex.liquidbounce.utils.aiming.RotationManager
import net.ccbluex.liquidbounce.utils.aiming.RotationsValueGroup
import net.ccbluex.liquidbounce.utils.aiming.aim.AimGoal
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.aiming.data.Surface
import net.ccbluex.liquidbounce.utils.aiming.utils.withFixedYaw
import net.ccbluex.liquidbounce.utils.block.SwingMode
import net.ccbluex.liquidbounce.utils.block.doPlacement
import net.ccbluex.liquidbounce.utils.block.targetfinding.BlockPlacementTarget
import net.ccbluex.liquidbounce.utils.block.targetfinding.isSeenByServer
import net.ccbluex.liquidbounce.utils.clicking.ClickTechnique
import net.ccbluex.liquidbounce.utils.clicking.Clicker
import net.ccbluex.liquidbounce.utils.client.SilentHotbar
import net.ccbluex.liquidbounce.utils.client.Timer
import net.ccbluex.liquidbounce.utils.entity.leavesBlock
import net.ccbluex.liquidbounce.utils.entity.rotation
import net.ccbluex.liquidbounce.utils.kotlin.EventPriorityConvention
import net.ccbluex.liquidbounce.utils.kotlin.Priority
import net.ccbluex.liquidbounce.utils.math.allEmpty
import net.ccbluex.liquidbounce.utils.math.copy
import net.ccbluex.liquidbounce.utils.math.geometry.Line
import net.ccbluex.liquidbounce.utils.movement.DirectionalInput
import net.ccbluex.liquidbounce.utils.network.MovePacketType
import net.ccbluex.liquidbounce.utils.raytracing.traceFromPlayer
import net.ccbluex.liquidbounce.utils.render.placement.PlacementRenderer
import net.minecraft.core.BlockPos
import net.minecraft.world.entity.Pose
import net.minecraft.world.level.block.Block
import net.minecraft.world.phys.BlockHitResult
import kotlin.math.max

/**
 * Scaffold module
 *
 * Places blocks under you.
 */
object ModuleScaffold : ClientModule("Scaffold", ModuleCategories.WORLD) {

    private val clutchGatedListener = object : EventListener {
        override fun parent() = ModuleScaffold

        override val running: Boolean
            get() = super.running && ModuleClutch.fall == null
    }

    val bridging = modes(clutchGatedListener, "Bridging", listOf("Technique"), { 0 }) {
        arrayOf<ScaffoldBridging>(
            ScaffoldBridgingBackward,
            ScaffoldBridgingForward,
            ScaffoldBridgingGodBridge,
            ScaffoldBridgingBreezily,
            ScaffoldBridgingTelly,
            ScaffoldBridgingAndromeda,
        )
    }.apply(::tagBy)

    /**
     * Scaffold tower mode
     */
    val towerMode = choices("Tower", 0) {
        arrayOf(
            ScaffoldTowerNone,
            ScaffoldTowerMotion,
            ScaffoldTowerPulldown,
            ScaffoldTowerKarhu,
            ScaffoldTowerVulcan,
            ScaffoldTowerHypixel
        )
    }

    internal val safeWalk = modes<Mode>(clutchGatedListener, "SafeWalk", { 0 }) {
        ModuleSafeWalk.safeWalkChoices(it, object : ModuleSafeWalk.Edge {
            override val placements
                get() = ModuleScaffold.placements

            override fun missesPlacement(input: DirectionalInput) = ScaffoldEdgeSafety.missesPlacement(input)

            override fun canJump(input: DirectionalInput) = ScaffoldEdgeSafety.canJumpAtEdge(input)
        })
    }

    internal object ScaffoldRotationValueGroup : RotationsValueGroup(this) {

        val considerInventory by boolean("ConsiderInventory", false)
        private val rotationTiming by enumChoice("RotationTiming", RotationTiming.NORMAL)
        val afterPlace by enumChoice("AfterPlace", AfterPlace.PRE_AIM)
        private val waitForServer by boolean("WaitForServer", false)

        val isOnTick
            get() = rotationTiming == RotationTiming.ON_TICK

        val isWaitingForServer
            get() = waitForServer && !isOnTick

        fun ticksToTurn(rotation: Rotation, from: Rotation = RotationManager.actualServerRotation) =
            if (isOnTick) 0 else aim.ticksToReach(from, AimGoal(rotation))

    }

    internal enum class RotationTiming(
        override val tag: String,
        override val tagAliases: List<String> = emptyList(),
    ) : Tagged {
        NORMAL("Normal"),
        ON_TICK("OnTick", listOf("OnTickSnap")),
    }

    internal enum class AfterPlace(override val tag: String) : Tagged {
        PRE_AIM("PreAim"),
        RESET("Reset"),
    }

    init {
        tree(ScaffoldAutoBlockFeature)
        tree(ScaffoldRotationValueGroup)
    }

    internal val clicker = tree(
        Clicker(this, mc.options.keyUse, null, maxCps = 100, technique = ClickTechnique.CONSTANT, cps = 20..20)
    )
    internal val minDist by float("MinDist", 0.0f, 0.0f..0.25f)
    private val timer by float("Timer", 1f, 0.01f..10f)

    init {
        tree(ScaffoldBlockItemSelection)
        tree(ScaffoldMovementPrediction)
        tree(ScaffoldDownFeature)
        tree(ScaffoldStabilizeMovementFeature)
    }

    private val sameYMode by enumChoice("SameY", SameYMode.OFF)

    @Suppress("unused")
    private enum class SameYMode(
        override val tag: String,
        val getTargetedBlockPos: (BlockPos) -> BlockPos?
    ) : Tagged {

        OFF("Off", { null }),

        /**
         * Places blocks at the same Y level as the player
         */
        ON("On", { blockPos -> blockPos.copy(y = placementY) }),

        /**
         * Places blocks at the same Y level only while the physical jump key is not held
         */
        JUMP_KEY("JumpKey", { blockPos ->
            (if (mc.options.keyJump.isDown) OFF else ON).getTargetedBlockPos(blockPos)
        }),

        /**
         * Places blocks at the same Y level as the player, but only if the player is not falling
         */
        FALLING("Falling", { blockPos ->
            (if (player.deltaMovement.y < 0.2) ON else OFF).getTargetedBlockPos(blockPos)
        }),

        /**
         * Similar to FALLING, but only when a certain velocity is triggered and after
         * 2 jumps
         */
        @Deprecated("Will be removed with the release of 0.43.0 and ported to LiquidBounce Legacy Add-on")
        HYPIXEL("Hypixel", { blockPos ->
            if (player.deltaMovement.y == -0.15233518685055708 && jumps >= 2) {
                jumps = 0

                blockPos.copy(y = startY)
            } else {
                blockPos.copy(y = startY - 1)
            }
        })

    }

    private val swingMode by enumChoice("Swing", SwingMode.DO_NOT_HIDE, SwingMode.INTERACT_CHOICES)

    init {
        tree(ScaffoldSprintControlFeature)
        tree(ScaffoldSimulatePlacementFeature)
        tree(ScaffoldAccelerationFeature)
        tree(ScaffoldStrafeFeature)
        tree(ScaffoldJumpStrafe)
        tree(ScaffoldSpeedLimiterFeature)
        tree(ScaffoldBlinkFeature)
    }

    /**
     * Temporarily turns on [net.ccbluex.liquidbounce.features.module.modules.movement.speed.ModuleSpeed]
     * while Scaffold is enabled.
     */
    val autoSpeed by boolean("AutoSpeed", false)

    private val renderer = tree(PlacementRenderer("Render", true, this, keep = false))

    internal var placementY = 0
        private set
    private var startY = 0
    private var jumps = 0
    private var placements = 0
    private var wasTowering = false
    private var going: Rotation? = null
    private var aimedTarget: BlockPlacementTarget? = null
    private var nextBlock: Block? = null

    internal var promised: BlockPlacementTarget? = null

    internal var isAimed = false
        private set

    internal var currentTarget: BlockPlacementTarget? = null
        private set

    internal var aim: Rotation? = null
        private set

    internal var hasStarted = false
        private set

    var currentOptimalLine: Line? = null
        private set

    var rawInput = DirectionalInput.NONE
        private set

    internal const val HELD_LOOK_TOLERANCE = 1.5f

    internal val isTowering: Boolean
        get() = towerMode.activeMode != ScaffoldTowerNone && mc.options.keyJump.isDown

    internal val isSameYEnabled: Boolean
        get() = sameYMode != SameYMode.OFF

    internal val isUsingSameY: Boolean
        get() = sameYMode != SameYMode.OFF && (sameYMode != SameYMode.JUMP_KEY || mc.options.keyJump.isDown)

    override val running: Boolean
        get() = super.running || ModuleClutch.fall != null

    internal val canClickUnseen: Boolean
        get() = !ScaffoldRotationValueGroup.isWaitingForServer || bridging.activeMode.canClickUnseen

    internal val hasInstantAim: Boolean
        get() = ScaffoldRotationValueGroup.ticksToTurn(Rotation(180f, 0f), from = Rotation.ZERO) == 0

    internal val canPlaceInAir: Boolean
        get() = hasStarted && (hasInstantAim || bridging.activeMode.canPlaceInAir)

    internal val isHopping: Boolean
        get() = !player.onGround() && !canPlaceInAir && player.y >= placementY + 1

    private val isResetting: Boolean
        get() = ScaffoldRotationValueGroup.afterPlace == AfterPlace.RESET && bridging.activeMode.allowsAfterPlace

    private val isPreAiming: Boolean
        get() = ScaffoldRotationValueGroup.afterPlace == AfterPlace.PRE_AIM && rawInput.isMoving &&
            ModuleClutch.fall == null && bridging.activeMode.allowsAfterPlace

    val blockCount: Int
        get() = ScaffoldBlockItemSelection.blockCount

    val isBlockBelow: Boolean
        get() {
            // Check if there is a collision box below the player
            // In this case we expand the bounding box by 0.5 in all directions and check if there is a collision
            // This might cause for "Spider-like" behavior, but it's the most reliable way to check
            // and usually the scaffold should start placing blocks
            return !world.getBlockCollisions(
                player,
                player.boundingBox.inflate(0.5, 0.0, 0.5).move(0.0, -1.05, 0.0)
            ).allEmpty()
        }

    override fun onEnabled() {
        // Placement Y is the Y coordinate of the block below the player
        placementY = player.blockPosition().y - 1
        startY = player.blockPosition().y
        jumps = 2

        ScaffoldMovementPlanner.reset()

        super.onEnabled()
    }

    override fun onDisabled() {
        reset()
    }

    internal fun reset() {
        NoFallBlink.waitUntilGround = false
        ScaffoldMovementPlanner.reset()
        ScaffoldMovementPrediction.reset()
        ScaffoldPlacement.reset()
        SilentHotbar.resetSlot(this)
        nextBlock = null
        EventManager.callEvent(BlockCountChangeEvent(null, null))
        currentTarget = null
        aimedTarget = null
        promised = null
        isAimed = false
        wasTowering = false
        going = null
        aim = null
        hasStarted = false
        placements = 0
        rawInput = DirectionalInput.NONE
        renderer.clearSilently()
    }

    @Suppress("unused")
    private val worldChangeHandler = handler<WorldChangeEvent> {
        reset()
    }

    @Suppress("unused")
    private val rotationUpdateHandler = handler<RotationUpdateEvent> {
        NoFallBlink.waitUntilGround = true
        going = null
        if (isTowering) {
            wasTowering = true
        }

        val bestStack = ScaffoldBlockItemSelection.selectBlockStack { nextBlock = it }
        ScaffoldPlacement.stack = bestStack
        val optimalLine = currentOptimalLine
        val activeBridging = bridging.activeMode
        val held = activeBridging.heldAim()
        val prediction = activeBridging.placementPos { pos, margin ->
            ScaffoldPlacement.aimFrom(pos, margin, bestStack)
        } ?: ScaffoldMovementPrediction.getPredictedPlacementPos(optimalLine)
        val predictedPos = prediction ?: player.position()
        val predictedPose = when {
            (safeWalk.activeMode as? ModuleSafeWalk.Legit)?.isSneakingEarly == true -> Pose.CROUCHING
            prediction == null -> player.pose
            else -> Pose.STANDING
        }

        val view = RotationManager.currentRotation ?: player.rotation
        aimedTarget = currentTarget?.takeIf { isAimed }
        val planned = held?.target ?: ScaffoldPlacement.findPlacementTarget(
            predictedPos,
            predictedPose,
            optimalLine,
            bestStack,
        )
        val target = promised?.takeIf { ScaffoldPlacement.hitForTarget(it, view) != null } ?: planned
        currentTarget = target
        promised = null

        isAimed = false
        val rotation = held?.rotation ?: ScaffoldPlacement.aimAt(target) ?: aim.takeIf { isPreAiming }
        activeBridging.hold(target, rotation)
        debugTarget(target, rotation) {
            rotation?.let { ScaffoldPlacement.hitForTarget(target, it) }?.location ?: target?.interactionPoint
        }
        rotation ?: return@handler
        debugParameter("ViewArrives") { "${ScaffoldRotationValueGroup.ticksToTurn(rotation)} ticks" }

        val isOnTick = ScaffoldRotationValueGroup.isOnTick
        val ticksAhead = if (isOnTick) 0 else max(ScaffoldRotationValueGroup.ticksToTurn(rotation), 1)
        if (isResetting && !isPlacementDue(ticksAhead)) {
            if (aim != null && !isOnTick) {
                turnTo(player.rotation)
            }
            aim = null
            return@handler
        }

        isAimed = target != null
        aim = rotation
        if (isOnTick) {
            going = rotation.normalize()
            return@handler
        }

        turnTo(
            rotation,
            surface = target?.let(ScaffoldPlacement::surfaceFor),
            tolerance = if (ScaffoldPlacement.isHoldingLook) HELD_LOOK_TOLERANCE else activeBridging.tolerance,
        ) { going ->
            this.going = going
            true
        }
    }

    private fun turnTo(
        rotation: Rotation,
        surface: Surface? = null,
        tolerance: Float = 0f,
        onGoing: ((going: Rotation) -> Boolean)? = null,
    ) = ScaffoldRotationValueGroup.rotateTo(
        rotation,
        Priority.IMPORTANT_FOR_PLAYER_LIFE,
        considerInventory = considerInventory,
        surface = surface,
        tolerance = tolerance,
        onGoing = onGoing,
    )

    @Suppress("unused")
    private val playerTickHandler = handler<PlayerTickEvent> {
        val target = currentTarget
        val rotation = going ?: (RotationManager.currentRotation ?: player.rotation).takeUnless { isAimed }
        going = null
        if (clicker.isClickTick) {
            click(target, rotation)
        }

        debugParameter("Placement") {
            when {
                clicker.ticksSinceLastClick == 0 -> "Placed"
                blockCount <= 0 -> "NoBlocks"
                target == null -> "NoTarget"
                !clicker.isClickTick -> "ClickNotDue"
                else -> "NotAimed"
            }
        }
    }

    private fun click(target: BlockPlacementTarget?, rotation: Rotation?) {
        if (!canClickUnseen) {
            val seen = RotationManager.serverRotation
            val (candidate, hit) = listOfNotNull(aimedTarget, target).firstNotNullOfOrNull { candidate ->
                ScaffoldPlacement.hitForTarget(candidate, seen)
                    ?.takeIf { world.getBlockState(candidate.placedBlock).canBeReplaced() }
                    ?.let { candidate to it }
            } ?: return
            place(candidate, hit, seen.normalize())
            return
        }
        val hit = if (target != null && rotation != null) ScaffoldPlacement.hitForTarget(target, rotation) else null
        if (hit == null || target == null || rotation == null) {
            return
        }
        if (ScaffoldRotationValueGroup.isWaitingForServer && !isNeeded(target, 0) &&
            !hit.blockPos.isSeenByServer()
        ) {
            return
        }
        place(target, hit, rotation.normalize())
    }

    private fun isPlacementDue(ticks: Int): Boolean {
        val target = currentTarget ?: return false
        return clicker.willClickAt(ticks) &&
            (ScaffoldRotationValueGroup.afterPlace == AfterPlace.PRE_AIM || isNeeded(target, ticks))
    }

    private fun isNeeded(target: BlockPlacementTarget, ticks: Int) =
        !player.onGround() || target.placedBlock.y >= player.blockY ||
            player.leavesBlock(rawInput, ticks = ticks + 1)

    private fun place(target: BlockPlacementTarget, hit: BlockHitResult, rotation: Rotation) {
        val hand = ScaffoldBlockItemSelection.handToPlaceWith() ?: return

        val previousFallOffPos = currentOptimalLine?.let(ScaffoldMovementPrediction::getFallOffPositionOnLine)
        val isOnTick = ScaffoldRotationValueGroup.isOnTick
        if (isOnTick && rotation != RotationManager.serverRotation) {
            network.send(MovePacketType.FULL.generatePacket(rotation))
        }

        var isTried = false
        clicker.click {
            var isPlaced = false
            if (!isTried) {
                isTried = true
                doPlacement(hit, rotation, hand, {
                    onPlaced(target.placedBlock)
                    currentTarget = null
                    ScaffoldMovementPrediction.onPlace(currentOptimalLine, previousFallOffPos)
                    isPlaced = true
                    true
                }, swingMode = swingMode)
            }
            isPlaced
        }

        if (isOnTick && RotationManager.serverRotation != player.rotation) {
            val camera = Rotation(player.withFixedYaw(rotation), player.xRot)
            network.send(MovePacketType.FULL.generatePacket(camera))
        }
    }

    private fun onPlaced(placed: BlockPos) {
        hasStarted = true
        placements++
        ScaffoldMovementPlanner.trackPlacedBlock(placed)
        renderer.addBlock(placed)
        ScaffoldBlinkFeature.onBlockPlacement()
        ScaffoldSprintControlFeature.onBlockPlacement()
    }

    @Suppress("unused")
    private val jumpHandler = handler<MovementInputEvent>(
        priority = (EventPriorityConvention.MODEL_STATE + 1).toShort()
    ) { event ->
        val jumps = event.jump && player.onGround() && !isTowering && ModuleClutch.fall == null &&
            !player.horizontalCollision
        if (jumps && !canPlaceInAir && ScaffoldEdgeSafety.landsOffBridge(event.directionalInput)) {
            event.jump = false
        }
    }

    @Suppress("unused")
    private val hopHandler = handler<MovementInputEvent>(
        priority = EventPriorityConvention.OBJECTION_AGAINST_EVERYTHING
    ) { event ->
        val hops = isHopping && bridging.activeMode.shouldHoldLook && ModuleClutch.fall == null &&
            player.hurtTime == 0
        if (hops && event.directionalInput != DirectionalInput.NONE &&
            ScaffoldEdgeSafety.landsOffBridge(event.directionalInput)
        ) {
            event.directionalInput = DirectionalInput.NONE
        }
    }

    @Suppress("unused")
    private val rawInputHandler = handler<MovementInputEvent>(
        priority = (EventPriorityConvention.MODEL_STATE + 1).toShort()
    ) { event ->
        rawInput = event.directionalInput
        currentOptimalLine = if (rawInput == DirectionalInput.NONE) {
            null
        } else {
            ScaffoldMovementPlanner.getOptimalMovementLine(rawInput)?.let(bridging.activeMode::wantedLine)
        }
    }

    @Suppress("unused")
    private val timerHandler = handler<GameTickEvent> {
        if (timer != 1f) {
            Timer.requestTimerSpeed(timer, Priority.IMPORTANT_FOR_USAGE_1, this@ModuleScaffold)
        }
    }

    @Suppress("unused")
    private val tickHandler = handler<GameTickEvent> {
        EventManager.callEvent(BlockCountChangeEvent(nextBlock, blockCount))

        if (player.onGround()) {
            // Placement Y is the Y coordinate of the block below the player
            placementY = player.blockPosition().y - 1
            jumps++
            wasTowering = false
        }
        if (isTowering) {
            wasTowering = true
        }

        if (mc.options.keyJump.isDown) {
            startY = player.blockPosition().y
            jumps = 2
        }

        val target = currentTarget
        val currentRotation = (RotationManager.currentRotation ?: player.rotation).normalize()

        if (ScaffoldAutoBlockFeature.alwaysHoldBlock) {
            ScaffoldBlockItemSelection.handleSilentBlockSelection(
                isValidBlock(player.inventory.getItem(player.inventory.selectedSlot)),
                isValidBlock(player.offhandItem),
            )
        }

        if (ScaffoldSimulatePlacementFeature.enabled) {
            ScaffoldSimulatePlacementFeature.simulate(
                ScaffoldPlacement.crosshairTarget(target, currentRotation) ?: traceFromPlayer(currentRotation),
                currentRotation,
                clicker,
                swingMode,
                ::onPlaced,
            )
        }

        debugParameter("Edge") {
            currentOptimalLine?.let(ScaffoldMovementPrediction::getFallOffPositionOnLine)
                ?.let { "%.2f".format(it.distanceTo(player.position())) } ?: "None"
        }
    }

    internal fun getTargetedPosition(blockPos: BlockPos) = when {
        isTowering || wasTowering -> towerMode.activeMode.getTargetedPosition(blockPos)
        ScaffoldDownFeature.running && ScaffoldDownFeature.shouldGoDown ->
            blockPos.offset(0, -2, 0)
        else -> {
            val isJumpingInPlace = player.input.keyPresses.jump &&
                (!DirectionalInput(mc.options).isMoving || player.horizontalCollision)
            val defaultTarget = if (isJumpingInPlace) blockPos.offset(0, -1, 0) else sameYPosition(blockPos)
            bridging.activeMode.targetedPosition(blockPos, defaultTarget, isJumpingInPlace)
        }
    }

    internal fun sameYPosition(blockPos: BlockPos) = sameYMode.getTargetedBlockPos(blockPos)
        ?: blockPos.offset(0, -1, 0)

}
