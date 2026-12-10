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

import net.ccbluex.agent.simulation.SimulatedInput
import net.ccbluex.agent.simulation.SimulatedPlayer
import net.ccbluex.agent.v26_3.toAgent
import net.ccbluex.liquidbounce.config.types.group.Mode
import net.ccbluex.liquidbounce.config.types.group.ToggleableValueGroup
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
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.bridging.ScaffoldBridgingBreezily
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.bridging.ScaffoldBridgingBackward
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.bridging.ScaffoldBridgingForward
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.bridging.ScaffoldBridgingGodBridge
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.bridging.ScaffoldBridgingTelly
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.features.ScaffoldAccelerationFeature
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.features.ScaffoldAutoBlockFeature
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.features.ScaffoldBlinkFeature
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.features.ScaffoldClutchFeature
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.features.ScaffoldDownFeature
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.features.ScaffoldJumpStrafe
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.features.ScaffoldMovementPrediction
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
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.aiming.data.Surface
import net.ccbluex.liquidbounce.utils.aiming.utils.RotationUtil
import net.ccbluex.liquidbounce.utils.aiming.utils.RotationUtil.angleDifference
import net.ccbluex.liquidbounce.utils.block.SwingMode
import net.ccbluex.liquidbounce.utils.block.doPlacement
import net.ccbluex.liquidbounce.utils.block.targetBlockPos
import net.ccbluex.liquidbounce.utils.block.targetfinding.BlockPlacementTarget
import net.ccbluex.liquidbounce.utils.clicking.ClickTechnique
import net.ccbluex.liquidbounce.utils.clicking.Clicker
import net.ccbluex.liquidbounce.utils.client.SilentHotbar
import net.ccbluex.liquidbounce.utils.client.Timer
import net.ccbluex.liquidbounce.utils.client.player
import net.ccbluex.liquidbounce.utils.entity.fromClientPlayer
import net.ccbluex.liquidbounce.utils.entity.moving
import net.ccbluex.liquidbounce.utils.entity.rotation
import net.ccbluex.liquidbounce.utils.entity.wouldBeCloseToFallOff
import net.ccbluex.liquidbounce.utils.item.PreferAverageHardBlocks
import net.ccbluex.liquidbounce.utils.item.PreferFavourableBlocks
import net.ccbluex.liquidbounce.utils.item.PreferFullCubeBlocks
import net.ccbluex.liquidbounce.utils.item.PreferSolidBlocks
import net.ccbluex.liquidbounce.utils.item.PreferStackSize
import net.ccbluex.liquidbounce.utils.item.PreferWalkableBlocks
import net.ccbluex.liquidbounce.utils.item.getBlock
import net.ccbluex.liquidbounce.utils.kotlin.EventPriorityConvention
import net.ccbluex.liquidbounce.utils.kotlin.Priority
import net.ccbluex.liquidbounce.utils.math.copy
import net.ccbluex.liquidbounce.utils.math.geometry.Line
import net.ccbluex.liquidbounce.utils.math.minus
import net.ccbluex.liquidbounce.utils.math.toBlockPos
import net.ccbluex.liquidbounce.utils.math.allEmpty
import net.ccbluex.liquidbounce.utils.movement.DirectionalInput
import net.ccbluex.liquidbounce.utils.raytracing.traceFromPlayer
import net.ccbluex.liquidbounce.utils.raytracing.traceFromPoint
import net.ccbluex.liquidbounce.utils.render.placement.PlacementRenderer
import net.ccbluex.liquidbounce.utils.sorting.ComparatorChain
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.InteractionHand
import net.minecraft.world.entity.Pose
import net.minecraft.world.item.BlockItem
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.item.context.UseOnContext
import net.minecraft.world.level.block.Block
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import kotlin.math.abs
import kotlin.math.max

/**
 * Scaffold module
 *
 * Places blocks under you.
 */
@Suppress("TooManyFunctions")
object ModuleScaffold : ClientModule("Scaffold", ModuleCategories.WORLD) {

    val bridging = modes(object : EventListener {
        override fun parent() = ModuleScaffold

        override val running: Boolean
            get() = super.running && ModuleClutch.fall == null
    }, "Bridging", listOf("Technique"), { 0 }) {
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

    internal val safeWalk = modes<Mode>(object : EventListener {
        override fun parent() = ModuleScaffold

        override val running: Boolean
            get() = super.running && ModuleClutch.fall == null
    }, "SafeWalk", { 0 }) {
        ModuleSafeWalk.safeWalkChoices(it, object : ModuleSafeWalk.Edge {
            override val placements
                get() = ModuleScaffold.placements

            override fun missesPlacement(input: DirectionalInput) = ModuleScaffold.missesPlacement(input)

            override fun canJump(input: DirectionalInput) = canJumpAtEdge(input)
        })
    }

    internal object ScaffoldRotationValueGroup : RotationsValueGroup(this, isTimed = true) {

        val considerInventory by boolean("ConsiderInventory", false)
        val afterPlace by enumChoice("AfterPlace", AfterPlace.PRE_AIM)
        val waitForServer by boolean("WaitForServer", false)

    }

    internal enum class AfterPlace(override val tag: String) : Tagged {
        PRE_AIM("PreAim"),
        RESET("Reset"),
    }

    init {
        tree(ScaffoldAutoBlockFeature)
        tree(ScaffoldRotationValueGroup)
    }

    private val clicker = tree(
        Clicker(this, mc.options.keyUse, null, maxCps = 100, technique = ClickTechnique.CONSTANT, cps = 20..20)
    )
    private val minDist by float("MinDist", 0.0f, 0.0f..0.25f)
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

    private object SimulatePlacementAttempts : ToggleableValueGroup(this, "SimulatePlacementAttempts", false) {
        val failedAttemptsOnly by boolean("FailedAttemptsOnly", true)
    }

    init {
        tree(ScaffoldSprintControlFeature)
        tree(SimulatePlacementAttempts)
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

    private var placementY = 0
    private var startY = 0
    private var jumps = 0
    private var placements = 0
    private var wasTowering = false
    private var isAimed = false
    private var going: Rotation? = null
    private var aimedTarget: BlockPlacementTarget? = null
    private var promised: BlockPlacementTarget? = null
    private var nextBlock: Block? = null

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
        get() = if (towerMode.activeMode != ScaffoldTowerNone && mc.options.keyJump.isDown) {
            this.wasTowering = true
            true
        } else {
            false
        }

    /**
     * [ModuleClutch] has scaffold build under a fall without enabling it.
     */
    override val running: Boolean
        get() = super.running || ModuleClutch.fall != null

    internal val canClickUnseen: Boolean
        get() = !ScaffoldRotationValueGroup.waitForServer || bridging.activeMode.canClickUnseen

    internal val hasInstantAim: Boolean
        get() = ScaffoldRotationValueGroup.calculateTicks(Rotation(180f, 0f), from = Rotation.ZERO) == 0

    internal val canPlaceInAir: Boolean
        get() = hasStarted && (hasInstantAim || ScaffoldBridgingTelly.running && ScaffoldBridgingTelly.canTurnAround)

    internal val isHopping: Boolean
        get() = !player.onGround() && !canPlaceInAir && player.y >= placementY + 1

    private val isResetting: Boolean
        get() = ScaffoldRotationValueGroup.afterPlace == AfterPlace.RESET && !ScaffoldBridgingTelly.isTellying

    private val isPreAiming: Boolean
        get() = ScaffoldRotationValueGroup.afterPlace == AfterPlace.PRE_AIM && rawInput.isMoving &&
            ModuleClutch.fall == null && !ScaffoldBridgingTelly.isTellying

    val blockCount: Int
        get() {
            fun ItemStack.blockCount() = if (isValidBlock(this)) this.count else 0

            return player.offhandItem.blockCount() + if (ScaffoldAutoBlockFeature.enabled) {
                findPlaceableSlots().sumOf { it.value.blockCount() }
            } else {
                player.inventory.getItem(player.inventory.selectedSlot).blockCount()
            }
        }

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

    /**
     * This comparator will estimate the value of a block. If this comparator says that Block A > Block B, Scaffold will
     * prefer Block A over Block B.
     * The chain will prefer the block that is solid. If both are solid, it goes to the next criteria
     * (in this case full cube) and so on
     */
    private val BLOCK_COMPARATOR_FOR_HOTBAR =
        ComparatorChain(
            PreferFavourableBlocks,
            PreferSolidBlocks,
            PreferFullCubeBlocks,
            PreferWalkableBlocks,
            PreferAverageHardBlocks(neutralRange = true),
            PreferStackSize.PREFER_MORE,
            PreferAverageHardBlocks(neutralRange = false),
        )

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
        updateRenderCount(null)
        currentTarget = null
        aimedTarget = null
        promised = null
        isAimed = false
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

    private fun updateRenderCount(count: Int?) {
        EventManager.callEvent(BlockCountChangeEvent(nextBlock, count))
    }

    @Suppress("unused")
    private val rotationUpdateHandler = handler<RotationUpdateEvent> {
        NoFallBlink.waitUntilGround = true
        going = null

        val bestStack = selectBlockStack()
        val optimalLine = currentOptimalLine
        val held = ScaffoldBridgingTelly.heldAim()
        val prediction = ScaffoldBridgingTelly.placementPos { pos, margin -> aimFrom(pos, margin) }
            ?: ScaffoldBridgingAndromeda.placementPos
            ?: ScaffoldMovementPrediction.getPredictedPlacementPos(optimalLine)
        val predictedPos = prediction ?: player.position()
        val predictedPose = when {
            (safeWalk.activeMode as? ModuleSafeWalk.Legit)?.isSneakingEarly == true -> Pose.CROUCHING
            prediction == null -> player.pose
            else -> Pose.STANDING
        }

        val view = RotationManager.currentRotation ?: player.rotation
        aimedTarget = currentTarget?.takeIf { isAimed }
        val planned = held?.target ?: findPlacementTarget(predictedPos, predictedPose, optimalLine, bestStack)
        val target = promised?.takeIf { hitFor(it, view) != null } ?: planned
        currentTarget = target
        promised = null

        isAimed = false
        val rotation = held?.rotation ?: aimAt(target) ?: aim.takeIf { isPreAiming }
        ScaffoldBridgingTelly.hold(target, rotation)
        debugTarget(target, rotation) { rotation?.let { hitFor(target, it) }?.location ?: target?.interactionPoint }
        rotation ?: return@handler
        debugParameter("ViewArrives") { "${ScaffoldRotationValueGroup.calculateTicks(rotation)} ticks" }

        if (isResetting && !isPlacementDue(max(ScaffoldRotationValueGroup.calculateTicks(rotation), 1))) {
            if (aim != null) {
                RotationManager.setRotationTarget(
                    ScaffoldRotationValueGroup.toRotationTarget(player.rotation, considerInventory = considerInventory),
                    Priority.IMPORTANT_FOR_PLAYER_LIFE,
                    this,
                )
            }
            aim = null
            return@handler
        }

        isAimed = target != null
        aim = rotation
        RotationManager.setRotationTarget(
            ScaffoldRotationValueGroup.toRotationTarget(
                rotation,
                considerInventory = considerInventory,
                surface = currentTarget?.let(::surface),
                tolerance = if (ScaffoldPlacement.isHoldingLook) HELD_LOOK_TOLERANCE else bridging.activeMode.tolerance,
                isRehearsed = ScaffoldBridgingTelly.isTellying,
                isDue = ::isPlacementDue,
                eyes = clickEyes.takeUnless { canClickUnseen },
            ),
            Priority.IMPORTANT_FOR_PLAYER_LIFE,
            this,
        ) { going -> this.going = going }
    }

    private fun selectBlockStack(): ItemStack {
        val blockInHotbar = findBestValidHotbarSlotForTarget() ?: run {
            nextBlock = null
            return ItemStack(Items.SANDSTONE, 64)
        }
        return player.inventory.getItem(blockInHotbar).also { nextBlock = it.getBlock() }
    }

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
            clickSeen(target)
            return
        }
        if (target == null || rotation == null) {
            return
        }
        val hit = hitFor(target, rotation) ?: return
        if (ScaffoldRotationValueGroup.waitForServer && !isNeeded(target, 0) && !isSeenByServer(hit.blockPos)) {
            return
        }
        place(target, hit, rotation.normalize())
    }

    private fun clickSeen(target: BlockPlacementTarget?) {
        val seen = RotationManager.serverRotation
        for (candidate in listOfNotNull(aimedTarget, target)) {
            val hit = hitFor(candidate, seen) ?: continue
            if (world.getBlockState(candidate.placedBlock).canBeReplaced()) {
                place(candidate, hit, seen.normalize())
                return
            }
        }
    }

    internal fun willClickAt(ticks: Int) = clicker.willClickAt(ticks)

    private fun isPlacementDue(ticks: Int): Boolean {
        val target = currentTarget ?: return false
        return clicker.willClickAt(ticks) &&
            (ScaffoldRotationValueGroup.afterPlace == AfterPlace.PRE_AIM || isNeeded(target, ticks))
    }

    private fun isNeeded(target: BlockPlacementTarget, ticks: Int) =
        !player.onGround() || target.placedBlock.y >= player.blockY ||
            ModuleSafeWalk.leavesBlock(rawInput, ticks = ticks + 1)

    private fun hitFor(target: BlockPlacementTarget?, rotation: Rotation) =
        crosshairTarget(target, rotation)?.takeIf(::isValidCrosshairTarget)

    private fun aimFrom(pos: Vec3, margin: Float): Rotation? {
        val needed = getTargetedPosition(pos.toBlockPos())
        val target = ScaffoldPlacement.search(pos, needed, Pose.STANDING, currentOptimalLine) ?: return null
        val aim = target.rotation
        if (margin == 0f) {
            return aim
        }
        val eyes = pos.add(0.0, player.getEyeHeight(Pose.STANDING).toDouble(), 0.0)
        val probes = arrayOf(
            Rotation(aim.yaw, aim.pitch - margin),
            Rotation(aim.yaw - margin, aim.pitch),
            Rotation(aim.yaw, aim.pitch + margin),
            Rotation(aim.yaw + margin, aim.pitch),
        )
        return aim.takeIf {
            probes.all { probe ->
                target.doesCrosshairTargetMatchRequirements(traceFromPoint(start = eyes, direction = probe.viewVector))
            }
        }
    }

    private fun findPlacementTarget(
        predictedPos: Vec3,
        predictedPose: Pose,
        optimalLine: Line?,
        bestStack: ItemStack,
    ): BlockPlacementTarget? = when {
        ModuleClutch.fall != null -> ScaffoldClutchFeature.findPlacementTarget(bestStack)
        else -> ScaffoldPlacement.findTarget(predictedPos, predictedPose, optimalLine, bestStack)
    }

    private fun aimAt(target: BlockPlacementTarget?): Rotation? = when {
        ModuleClutch.fall != null -> target?.rotation
        else -> ScaffoldPlacement.rotation(target)
    }

    private fun surface(target: BlockPlacementTarget): Surface? = when {
        ModuleClutch.fall != null -> ScaffoldClutchFeature.surface(target) ?: ScaffoldPlacement.surface(target)
        ScaffoldPlacement.isHoldingLook || bridging.activeMode.isFacingForward -> null
        else -> ScaffoldPlacement.surface(target)
    }

    private fun crosshairTarget(target: BlockPlacementTarget?, rotation: Rotation): BlockHitResult? = when {
        ModuleClutch.fall != null -> ScaffoldClutchFeature.hitFor(target, rotation)
        else -> ScaffoldPlacement.hitFor(target, rotation)
    }

    private fun place(target: BlockPlacementTarget, hit: BlockHitResult, rotation: Rotation) {
        val hand = handToPlaceWith() ?: return

        val previousFallOffPos = currentOptimalLine?.let(ScaffoldMovementPrediction::getFallOffPositionOnLine)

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
    }

    private fun handToPlaceWith(): InteractionHand? {
        val hasBlockInOffHand = isValidBlock(player.offhandItem)
        val hasBlockInMainHand = handleSilentBlockSelection(
            isValidBlock(player.inventory.getItem(player.inventory.selectedSlot)),
            hasBlockInOffHand,
        )

        return when {
            hasBlockInMainHand -> InteractionHand.MAIN_HAND
            hasBlockInOffHand -> InteractionHand.OFF_HAND
            else -> null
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

    internal fun canJumpAtEdge(input: DirectionalInput): Boolean = when {
        !hasStarted || blockCount < 3 || isLiningUp() || ScaffoldBridgingAndromeda.running -> false
        ScaffoldBridgingTelly.isTellying -> ScaffoldBridgingTelly.canJump(input)
        canPlaceInAir -> true
        else -> sameYMode == SameYMode.OFF && bridging.activeMode.shouldHoldLook && currentTarget?.let {
            ScaffoldPlacement.canPlaceInJump(it, RotationManager.currentRotation ?: player.rotation, input)
        } == true
    }

    @Suppress("unused")
    private val jumpHandler = handler<MovementInputEvent>(
        priority = (EventPriorityConvention.MODEL_STATE + 1).toShort()
    ) { event ->
        val jumps = event.jump && player.onGround() && !isTowering && ModuleClutch.fall == null &&
            !player.horizontalCollision
        if (jumps && !canPlaceInAir && landsOffBridge(event.directionalInput)) {
            event.jump = false
        }
    }

    @Suppress("unused")
    private val hopHandler = handler<MovementInputEvent>(
        priority = EventPriorityConvention.OBJECTION_AGAINST_EVERYTHING
    ) { event ->
        val hops = isHopping && bridging.activeMode.shouldHoldLook && ModuleClutch.fall == null &&
            player.hurtTime == 0
        if (hops && event.directionalInput != DirectionalInput.NONE && landsOffBridge(event.directionalInput)) {
            event.directionalInput = DirectionalInput.NONE
        }
    }

    internal fun landsOffBridge(input: DirectionalInput, bridgeY: Double = player.y): Boolean {
        val isSteady = RotationManager.currentRotation == null ||
            ScaffoldPlacement.heldLook != null && !isLiningUp()
        val yawOffsets = if (isSteady) floatArrayOf(0f) else floatArrayOf(-30f, 0f, 30f)
        return yawOffsets.any { offset ->
            val simulation = SimulatedPlayer.fromClientPlayer(
                SimulatedInput(input.toInput(jump = true, sprint = player.isSprinting).toAgent())
            )
            simulation.yRot += offset
            val landed = generateSequence { simulation.tick() }.take(100)
                .takeWhile { simulation.position().y >= bridgeY - 0.5 }
                .any { simulation.onGround() }
            if (!landed) {
                return@any true
            }
            simulation.input = SimulatedInput(input.toInput(sprint = player.isSprinting).toAgent())
            repeat(3) { simulation.tick() }
            simulation.wouldBeCloseToFallOff(simulation.position())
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

    internal fun missesPlacement(input: DirectionalInput): Boolean {
        val target = currentTarget
        if (blockCount <= 0 || target == null || !clicker.willClickAt(1)) {
            return true
        }
        if (ScaffoldRotationValueGroup.isPacket) {
            return aimAt(target)?.let { hitFor(target, it) } == null
        }
        val view = RotationManager.currentRotation ?: player.rotation
        if (isLiningUp() || !isAimed) {
            return true
        }
        val isResting = aim?.let { view.rotationDeltaLengthTo(it) <= RotationUtil.gcd } == true
        if (isResting && canClickUnseen && hitFor(target, view) != null) {
            val stillHits = ModuleClutch.fall != null || ScaffoldBridgingForward.isExpanding ||
                ScaffoldPlacement.canPlaceInTime(target, view, input, requireMargin = false)
            if (stillHits) {
                return false
            }
        }
        if (ModuleClutch.fall != null || ScaffoldBridgingForward.isExpanding) {
            return true
        }
        promised = target.takeIf { ScaffoldPlacement.canPlaceInTime(it, view, input) }
        return promised == null
    }

    internal fun isLiningUp(): Boolean {
        val look = ScaffoldPlacement.heldLook ?: return false
        val view = RotationManager.currentRotation ?: player.rotation
        val margin = max(HELD_LOOK_TOLERANCE, RotationUtil.gcd.toFloat())
        val moves = RotationManager.lastRotation?.let { view.rotationDeltaLengthTo(it) >= RotationUtil.gcd / 2 } == true
        return abs(angleDifference(view.yaw, look.yaw)) > margin || abs(view.pitch - look.pitch) > margin || moves
    }

    @Suppress("unused")
    private val timerHandler = handler<GameTickEvent> {
        if (timer != 1f) {
            Timer.requestTimerSpeed(timer, Priority.IMPORTANT_FOR_USAGE_1, this@ModuleScaffold)
        }
    }

    @Suppress("unused")
    private val tickHandler = handler<GameTickEvent> {
        updateRenderCount(blockCount)

        if (player.onGround()) {
            // Placement Y is the Y coordinate of the block below the player
            placementY = player.blockPosition().y - 1
            jumps++
            wasTowering = false
        }

        if (mc.options.keyJump.isDown) {
            startY = player.blockPosition().y
            jumps = 2
        }

        val target = currentTarget
        val currentRotation = (RotationManager.currentRotation ?: player.rotation).normalize()

        if (ScaffoldAutoBlockFeature.alwaysHoldBlock) {
            handleSilentBlockSelection(
                isValidBlock(player.inventory.getItem(player.inventory.selectedSlot)),
                isValidBlock(player.offhandItem),
            )
        }

        if (SimulatePlacementAttempts.enabled) {
            simulatePlacementAttempt(
                crosshairTarget(target, currentRotation) ?: traceFromPlayer(currentRotation),
                currentRotation,
            )
        }

        debugParameter("Edge") {
            currentOptimalLine?.let(ScaffoldMovementPrediction::getFallOffPositionOnLine)
                ?.let { "%.2f".format(it.distanceTo(player.position())) } ?: "None"
        }
    }

    private fun simulatePlacementAttempt(clickerTarget: BlockHitResult, rotation: Rotation) {
        // Prioritize by all means the main hand if it has a block
        val suitableHand = InteractionHand.entries.firstOrNull {
            isValidBlock(player.getItemInHand(it))
        }

        if (simulatePlacementAttempts(clickerTarget, suitableHand) && player.moving && clicker.isClickTick) {
            clicker.click {
                doPlacement(clickerTarget, rotation, suitableHand!!, {
                    onPlaced(clickerTarget.targetBlockPos)
                    true
                }, swingMode = swingMode)
                true
            }
        }
    }

    private fun findPlaceableSlots() = buildList(9) {
        for (i in 0..8) {
            val stack = player.inventory.getItem(i)

            if (isValidBlock(stack)) {
                add(IndexedValue(i, stack))
            }
        }
    }

    private fun findBestValidHotbarSlotForTarget(): Int? {
        val placeableSlots = findPlaceableSlots()
        val doNotUseBelowCount = ScaffoldAutoBlockFeature.doNotUseBelowCount

        val (slot, _) = placeableSlots
            .filter { (_, stack) -> stack.count > doNotUseBelowCount }
            .maxWithOrNull { o1, o2 -> BLOCK_COMPARATOR_FOR_HOTBAR.compare(o1.value, o2.value) }
            ?: placeableSlots.maxWithOrNull { o1, o2 -> BLOCK_COMPARATOR_FOR_HOTBAR.compare(o1.value, o2.value) }
            ?: return null

        return slot
    }

    internal fun isValidCrosshairTarget(rayTraceResult: BlockHitResult): Boolean {
        val diff = rayTraceResult.location - player.eyePosition

        val side = rayTraceResult.direction

        // Apply minDist
        if (side.axis != Direction.Axis.Y) {
            val dist = if (side == Direction.NORTH || side == Direction.SOUTH) diff.z else diff.x

            if (abs(dist) < minDist) {
                return false
            }
        }

        return true
    }

    internal fun getTargetedPosition(blockPos: BlockPos) = when {
        isTowering || wasTowering -> towerMode.activeMode.getTargetedPosition(blockPos)
        ScaffoldDownFeature.running && ScaffoldDownFeature.shouldGoDown ->
            blockPos.offset(0, -2, 0)
        ScaffoldBridgingAndromeda.prepareTarget != null ->
            ScaffoldBridgingAndromeda.prepareTarget!!
        ScaffoldBridgingAndromeda.isBuildingCeiling ->
            blockPos.offset(0, 3, 0)
        player.input.keyPresses.jump && (!DirectionalInput(mc.options).isMoving || player.horizontalCollision) ->
            blockPos.offset(0, -1, 0)
        else -> ScaffoldBridgingTelly.supportOf(sameYPosition(blockPos))
    }

    internal fun sameYPosition(blockPos: BlockPos) = sameYMode.getTargetedBlockPos(blockPos)
        ?: blockPos.offset(0, -1, 0)

    private fun simulatePlacementAttempts(
        hitResult: BlockHitResult?,
        suitableHand: InteractionHand?,
    ): Boolean {
        val stack = suitableHand?.let(player::getItemInHand) ?: return false

        if (hitResult == null || !SimulatePlacementAttempts.enabled) {
            return false
        }

        if (hitResult.type != HitResult.Type.BLOCK) {
            return false
        }

        val context = UseOnContext(player, suitableHand, hitResult)

        val canPlaceOnFace = (stack.item as BlockItem).getPlacementState(BlockPlaceContext(context)) != null

        return when {
            SimulatePlacementAttempts.failedAttemptsOnly -> {
                !canPlaceOnFace
            }

            sameYMode != SameYMode.OFF &&
                (sameYMode != SameYMode.JUMP_KEY || mc.options.keyJump.isDown) -> {
                context.clickedPos.y == placementY && (hitResult.direction != Direction.UP || !canPlaceOnFace)
            }

            else -> {
                val isTargetUnderPlayer = context.clickedPos.y <= player.blockY - 1
                val isTowering =
                    context.clickedPos.y == player.blockY - 1 &&
                        canPlaceOnFace &&
                        context.clickedFace == Direction.UP

                isTargetUnderPlayer && !isTowering
            }
        }
    }

    private fun handleSilentBlockSelection(hasBlockInMainHand: Boolean, hasBlockInOffHand: Boolean): Boolean {
        // Handle silent block selection
        if (ScaffoldAutoBlockFeature.enabled && !hasBlockInMainHand && !hasBlockInOffHand) {
            val bestMainHandSlot = findBestValidHotbarSlotForTarget()

            if (bestMainHandSlot != null) {
                SilentHotbar.selectSlotSilently(
                    this, bestMainHandSlot,
                    ScaffoldAutoBlockFeature.slotResetDelay
                )

                return true
            } else {
                SilentHotbar.resetSlot(this)
            }
        } else {
            SilentHotbar.resetSlot(this)
        }

        return hasBlockInMainHand
    }

}

private val clickEyes = {
    val input = SimulatedInput.fromClientPlayer(DirectionalInput(player.input))
    val simulation = SimulatedPlayer.fromClientPlayer(input)
    simulation.yRot = RotationManager.movementYaw
    simulation.tick()
    simulation.eyePosition
}

private fun isSeenByServer(pos: BlockPos) =
    Surface(AABB(pos), throughWalls = true, reach = player.blockInteractionRange())
        .isHitBy(player.eyePosition, RotationManager.serverRotation)
