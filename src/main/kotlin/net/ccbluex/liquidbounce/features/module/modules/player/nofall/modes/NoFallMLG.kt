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
package net.ccbluex.liquidbounce.features.module.modules.player.nofall.modes

import net.ccbluex.agent.simulation.FallingPlayer
import net.ccbluex.liquidbounce.config.types.group.ToggleableValueGroup
import net.ccbluex.liquidbounce.event.events.GameTickEvent
import net.ccbluex.liquidbounce.event.events.MovementInputEvent
import net.ccbluex.liquidbounce.event.events.RotationUpdateEvent
import net.ccbluex.liquidbounce.event.events.WorldChangeEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.modules.movement.ModuleFreeze
import net.ccbluex.liquidbounce.features.module.modules.player.nofall.ModuleNoFall
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.ScaffoldBlockItemSelection
import net.ccbluex.liquidbounce.utils.aiming.PostRotationExecutor
import net.ccbluex.liquidbounce.utils.aiming.RotationManager
import net.ccbluex.liquidbounce.utils.aiming.RotationsValueGroup
import net.ccbluex.liquidbounce.utils.block.doPlacement
import net.ccbluex.liquidbounce.utils.block.fallDamageMultiplier
import net.ccbluex.liquidbounce.utils.block.isInteractable
import net.ccbluex.liquidbounce.utils.block.liquid.TimedPickupTracker
import net.ccbluex.liquidbounce.utils.block.liquid.canPlaceStandaloneFluid
import net.ccbluex.liquidbounce.utils.block.liquid.planPlacementAtPos
import net.ccbluex.liquidbounce.utils.block.liquid.requiresSneakForAdjacentFluidPlacement
import net.ccbluex.liquidbounce.utils.block.state
import net.ccbluex.liquidbounce.utils.block.targetfinding.PlacementPlan
import net.ccbluex.liquidbounce.utils.block.targetfinding.resolvePlacementAt
import net.ccbluex.liquidbounce.utils.block.targetfinding.verifyClick
import net.ccbluex.liquidbounce.utils.client.SilentHotbar
import net.ccbluex.liquidbounce.utils.client.isOlderThan1_21
import net.ccbluex.liquidbounce.utils.client.isOlderThan1_21_2
import net.ccbluex.liquidbounce.utils.entity.fallingPlayer
import net.ccbluex.liquidbounce.utils.entity.rotation
import net.ccbluex.liquidbounce.utils.inventory.HotbarItemSlot
import net.ccbluex.liquidbounce.utils.inventory.Slots
import net.ccbluex.liquidbounce.utils.inventory.findClosestSlot
import net.ccbluex.liquidbounce.utils.kotlin.EventPriorityConvention.FINAL_DECISION
import net.ccbluex.liquidbounce.utils.kotlin.Priority
import net.ccbluex.liquidbounce.utils.movement.DirectionalInput
import net.ccbluex.liquidbounce.utils.world.waterEvaporates
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.item.BlockItem
import net.minecraft.world.item.Item
import net.minecraft.world.item.Items
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.ScaffoldingBlock
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.material.Fluids
import java.util.Comparator.comparingInt

@Suppress("TooManyFunctions")
internal object NoFallMLG : NoFallMode("MLG") {
    private const val PICKUP_TRACKER_CAPACITY = 8
    private const val SCAFFOLDING_ATTEMPT_TIMEOUT_TICKS = 20

    private val MLG_PRIORITY: Comparator<HotbarItemSlot> =
        comparingInt<HotbarItemSlot> {
            when (it.itemStack.item) {
                Items.WATER_BUCKET -> 0
                Items.LADDER -> 2
                Items.HAY_BLOCK, Items.HONEY_BLOCK -> 3
                else -> 1
            }
        }.thenComparing(HotbarItemSlot.PREFER_NEARBY)

    private val minFallDist by float("MinFallDistance", 5f, 2f..50f)

    private object PickupWater : ToggleableValueGroup(NoFallMLG, "PickUpWater", true) {
        /**
         * Don't pick up before the lower bound, don't pick up after the upper bound
         */
        val pickupSpan by intRange("PickupSpan", 200..1000, 0..10000, "ms")
    }

    private object Ladder : ToggleableValueGroup(NoFallMLG, "Ladder", true) {
        val placeSupport by boolean("PlaceSupport", true)
        val adjustMovement by boolean("AdjustMovement", true)
    }

    private var ladderTarget: NoFallLadder? = null

    /** The keys the plan for [ladderTarget] was made for, which the player is steered with until it is up. */
    private var ladderInput: DirectionalInput? = null
    private var placedSupport = false
    private val rotations = tree(RotationsValueGroup(this))

    private var currentTarget: PlacementAction? = null
    private val pickupTracker = TimedPickupTracker(PICKUP_TRACKER_CAPACITY)
    private var scaffoldingTarget: BlockPos? = null
    private var scaffoldingPlacedAtTick = 0
    private var forceSneak = false

    private val netherItems =
        setOf(
            // overworld
            Items.SCAFFOLDING,
            Items.COBWEB,
            Items.POWDER_SNOW_BUCKET,
            Items.HAY_BLOCK,
            Items.SLIME_BLOCK,
            Items.HONEY_BLOCK,
            Items.LADDER,
            // nether
            Items.TWISTING_VINES,
        )
    private val normalItems = netherItems + Items.WATER_BUCKET

    private val itemsForMLG
        get() = if (world.waterEvaporates) netherItems else normalItems

    init {
        tree(PickupWater)
        tree(Ladder)
    }

    override val running: Boolean
        get() = super.running && !ModuleFreeze.running

    override fun disable() {
        SilentHotbar.resetSlot(this)
        resetState()
    }

    private fun resetState() {
        currentTarget = null
        pickupTracker.clear()
        ladderTarget = null
        placedSupport = false
        scaffoldingTarget = null
        forceSneak = false
    }

    @Suppress("unused")
    private val worldChangeHandler = handler<WorldChangeEvent> {
        resetState()
    }

    @Suppress("unused")
    private val movementInputHandler = handler<MovementInputEvent>(priority = FINAL_DECISION) { event ->
        if (forceSneak) {
            event.sneak = true
        }
        val ladder = ladderTarget ?: return@handler
        if (Ladder.adjustMovement && !player.onGround() && player.fallDistance > playerSafeFallDistance) {
            val steer = ladderInput ?: ladder.safeEntry(event.directionalInput, adjust = true)?.input
            steer?.let { event.directionalInput = it }
        }
    }

    internal fun isCatchingOnLadder(pos: BlockPos) = running && ladderTarget?.pos == pos

    private fun maintainLadder(): Boolean {
        val target = ladderTarget
        ladderTarget = null
        ladderInput = null
        if (player.onGround() || player.fallDistance <= playerSafeFallDistance) {
            placedSupport = false
            return false
        }
        val ladder = target
            ?.takeIf { Ladder.enabled && player.y >= it.pos.y }
            ?.let { NoFallLadder.at(it.pos) }
            ?.takeIf { it.safeEntry(DirectionalInput(player.input), Ladder.adjustMovement) != null }
            ?: return false
        ladderTarget = ladder
        return true
    }

    @Suppress("unused")
    private val tickMovementHandler =
        handler<RotationUpdateEvent> {
            forceSneak = false

            if (maintainLadder() || maintainScaffoldingAttempt()) {
                currentTarget = null
                return@handler
            }

            val currentGoal = this.getCurrentGoal()
            forceSneak = currentGoal?.requiresSneak == true
            if (currentGoal == null || !shouldPrepareMlgAction(
                    currentGoal.collisionTick,
                    rotations.calculateTicks(currentGoal.plan.placementTarget.rotation),
                    currentGoal.requiresSneak,
                    player.isShiftKeyDown,
                )
            ) {
                currentTarget = null
                return@handler
            }

            // A block that opens a screen has to be clicked while sneaking, and the sneak reaches the player in a
            // tick of its own: the click waits for it instead of opening the screen.
            currentTarget = currentGoal.takeUnless { it.requiresSneak && !player.isShiftKeyDown }

            RotationManager.setRotationTarget(
                currentGoal.plan.placementTarget.rotation,
                valueGroup = rotations,
                priority = Priority.IMPORTANT_FOR_PLAYER_LIFE,
                provider = ModuleNoFall,
            )
        }

    @Suppress("unused")
    private val tickHandler = handler<GameTickEvent> {
        val action = currentTarget ?: return@handler

        if (isOlderThan1_21) {
            currentTarget = null
            PostRotationExecutor.addTask(ModuleNoFall, postMove = true, priority = true) {
                executePlacement(action)
            }
            return@handler
        }

        executePlacement(action)
    }

    private fun executePlacement(action: PlacementAction) {
        val target = action.plan

        val rotation = RotationManager.currentRotation ?: player.rotation
        val rayTraceResult = target.placementTarget.verifyClick(rotation) ?: return

        if (target.hotbarItemSlot.itemStack.item !== action.item ||
            !SilentHotbar.selectSlotSilently(this, target.hotbarItemSlot, 1)
        ) {
            currentTarget = null
            return
        }

        val targetStateBefore = target.targetPos.state
        val onSuccess: () -> Boolean = { onPlaced(action, target.targetPos, targetStateBefore) }

        doPlacement(
            rayTraceResult,
            rotation,
            hand = target.hotbarItemSlot.useHand,
            onItemUseSuccess = onSuccess,
            onPlacementSuccess = onSuccess,
        )

        currentTarget = null
    }

    /** Whether the placement went through, and what has to be kept up afterwards if it did. */
    private fun onPlaced(action: PlacementAction, targetPos: BlockPos, targetStateBefore: BlockState?): Boolean {
        if (!action.wasApplied(targetStateBefore)) {
            return false
        }

        if (action.type == MlgPlacementActionType.MLG && action.item === Items.WATER_BUCKET) {
            pickupTracker.record(targetPos)
        }

        val ladder = action.ladder
        if (ladder != null) {
            if (action.item === Items.LADDER) {
                ladderTarget = NoFallLadder.at(targetPos)
                ladderInput = null
            } else {
                placedSupport = true
            }
        }

        if (action.type == MlgPlacementActionType.SCAFFOLDING) {
            scaffoldingTarget = targetPos
            scaffoldingPlacedAtTick = player.tickCount
            forceSneak = true
        }

        return true
    }

    /**
     * Finds something to do, either
     * 1. Preventing fall damage by placing something
     * 2. Picking up water which we placed earlier to prevent fall damage
     */
    private fun getCurrentGoal(): PlacementAction? {
        getCurrentMLGPlacementPlan()?.let {
            return it
        }

        if (PickupWater.enabled) {
            return getCurrentPickupTarget()
        }

        return null
    }

    /**
     * Finds a position to pickup placed water from
     */
    private fun getCurrentPickupTarget(): PlacementAction? {
        if (!canPickUpWaterSafely()) {
            return null
        }

        val bestPickupItem = Slots.OffhandWithHotbar.findClosestSlot(Items.BUCKET) ?: return null

        // Remove all time outed/invalid pickup targets from the list
        pickupTracker.prune(PickupWater.pickupSpan.last.toLong(), TimedPickupTracker.PickupFilter.WATER)

        val pickupPos = pickupTracker.firstEligible(PickupWater.pickupSpan.first.toLong()) ?: return null
        val plan = planPlacementAtPos(pickupPos, bestPickupItem) ?: return null
        return PlacementAction(
            plan,
            MlgPlacementActionType.PICKUP_WATER,
            Items.BUCKET,
            requiresSneak = plan.interactedBlockIsInteractable,
        )
    }

    private fun canPickUpWaterSafely(): Boolean {
        return player.isInWater || player.onGround() || player.fallDistance <= minFallDist
    }

    /**
     * Find a way to prevent fall damage if we are falling.
     */
    @Suppress("CognitiveComplexMethod", "LoopWithTooManyJumpStatements")
    private fun getCurrentMLGPlacementPlan(): PlacementAction? {
        if (player.fallDistance <= minFallDist) {
            return null
        }

        val collision = player.fallingPlayer(RotationManager.movementYaw).findCollision(20) ?: return null
        val collisionPos = collision.pos ?: return null

        if (collisionPos.fallDamageMultiplier(player) <= 0f) {
            return null
        }

        val targetPos = collisionPos.above()
        val candidates = Slots.OffhandWithHotbar
            .filter { it.itemStack.item in itemsForMLG }
            .sortedWith(MLG_PRIORITY)

        for (slot in candidates) {
            if (slot.itemStack.item === Items.LADDER) {
                val action = planLadder(targetPos, slot) ?: continue
                ladderTarget = action.ladder
                ladderInput = action.input
                return action
            }
            val plan = planPlacementAtPos(targetPos, slot) ?: continue
            val item = slot.itemStack.item

            if (item === Items.WATER_BUCKET && !plan.canPlaceExposedWaterAtTarget()) {
                continue
            }

            val requiresSneak = item === Items.SCAFFOLDING || plan.interactedBlockIsInteractable ||
                item === Items.WATER_BUCKET && plan.placementTarget.interactedBlockPos.state
                    ?.requiresSneakForAdjacentFluidPlacement(Fluids.WATER) == true

            if (!plan.canPlaceBlockItemAtTarget()) {
                continue
            }

            if (item === Items.SCAFFOLDING && !canUseScaffoldingAt(targetPos)) {
                continue
            }

            // On pre-1.21.2 servers, sneaking on slime still causes fall damage.
            if (item === Items.SLIME_BLOCK && isOlderThan1_21_2 &&
                (requiresSneak || player.isShiftKeyDown)
            ) {
                continue
            }

            val type = if (item === Items.SCAFFOLDING) {
                MlgPlacementActionType.SCAFFOLDING
            } else {
                MlgPlacementActionType.MLG
            }
            // Scaffolding catches the fall while the player passes through it, a tick before the landing, so its
            // block has to be in one tick earlier than the blocks that catch the landing itself.
            val collisionTick = if (type == MlgPlacementActionType.SCAFFOLDING) {
                collision.tick?.minus(1)
            } else {
                collision.tick
            }
            return PlacementAction(plan, type, item, requiresSneak, collisionTick)
        }

        return null
    }

    private fun planLadder(pos: BlockPos, slot: HotbarItemSlot): PlacementAction? {
        if (!Ladder.enabled || player.y < pos.y) {
            return null
        }
        bestLadderPlan(pos, slot, support = null)?.let { return it }
        if (placedSupport || !Ladder.placeSupport) {
            return null
        }
        return supportSlot()?.let { bestLadderPlan(pos, slot, it) }
    }

    /** A block to hang the ladder on where the wall offers no face for it, which is placed right before the ladder. */
    private fun supportSlot(): HotbarItemSlot? = Slots.OffhandWithHotbar.filter {
        val stack = it.itemStack
        val block = (stack.item as? BlockItem)?.block ?: return@filter false
        stack.item !in itemsForMLG && ScaffoldBlockItemSelection.isValidBlock(stack) &&
            !ScaffoldBlockItemSelection.isBlockUnfavourable(stack) &&
            !block.isInteractable(block.defaultBlockState())
    }.minWithOrNull(HotbarItemSlot.PREFER_NEARBY)

    /**
     * The facing whose entry the player still reaches in time. The ladder goes into the block the player enters at
     * that tick, which is a block before the one it lands in as long as it still moves sideways, and the rotation and
     * the click before the ladder have to fit into the ticks that are left.
     */
    private fun bestLadderPlan(
        pos: BlockPos,
        slot: HotbarItemSlot,
        support: HotbarItemSlot?,
    ): PlacementAction? {
        val entries = NoFallLadder.entries(pos, DirectionalInput(player.input), Ladder.adjustMovement)
        val plans = HashMap<BlockPos, List<LadderPlan>>()
        for (entry in entries) {
            val column = entry.column(pos.y)
            val candidates = plans.getOrPut(column) { ladderPlans(column, slot, support) }
            var best: LadderPlan? = null
            var margin = 0.0
            for (plan in candidates) {
                // The turn to the click has to fit into the ticks the fall leaves as well: a facing the player cannot
                // turn to before it enters never gets its click out, however much room it leaves for the body.
                if (entry.tick - plan.followUp < plan.rotationTicks) {
                    continue
                }
                // Only the two-stage plan needs its first click validated: a ladder hung on a wall is one click,
                // and where it lands is what `shouldPrepareMlgAction` and the click verification decide.
                if (plan.followUp > 0 && !entry.clicksWithinReach(plan)) {
                    continue
                }
                val clearance = plan.ladder.clearance(entry)
                if (clearance > margin) {
                    margin = clearance
                    best = plan
                }
            }
            if (best != null) {
                return best.action.copy(collisionTick = entry.tick - best.followUp, input = entry.input)
            }
        }
        return null
    }

    /**
     * Whether the click that starts [plan] still lands. It is due [LadderPlan.followUp] ticks before the entry, so a
     * plan whose click is out of reach there never gets the support in, and the fall goes to a single placement.
     */
    private fun NoFallLadder.Entry.clicksWithinReach(plan: LadderPlan): Boolean {
        val eye = eyeAt((tick - plan.followUp).coerceAtLeast(0)) ?: return false
        val reach = maxOf(player.blockInteractionRange(), player.entityInteractionRange())
        return eye.distanceTo(plan.action.plan.placementTarget.interactionPoint) <= reach
    }

    private fun ladderPlans(column: BlockPos, slot: HotbarItemSlot, support: HotbarItemSlot?): List<LadderPlan> {
        if (column.state?.canBeReplaced() != true) {
            return emptyList()
        }
        return Direction.Plane.HORIZONTAL.mapNotNull { ladderPlan(slot, support, NoFallLadder(column, it)) }
    }

    private fun ladderPlan(
        slot: HotbarItemSlot,
        support: HotbarItemSlot?,
        ladder: NoFallLadder,
    ): LadderPlan? {
        val plan = if (support == null) {
            if (ladder.support.state?.isFaceSturdy(world, ladder.support, ladder.facing) != true) {
                return null
            }
            ladder.placement(slot)
        } else {
            ladder.supportPlacement(support).takeIf { it.canPlaceBlockItemAtTarget() }
                ?: planPlacementAtPos(ladder.support, support)
                ?: return null
        }
        if (!plan.canPlaceBlockItemAtTarget()) {
            return null
        }
        // Both blocks arrive a tick after their click, and the ladder is clicked on a face of its own, which costs
        // the turn from the support to it: the support cannot be taken back once it is up.
        val followUp = if (support == null) {
            0
        } else {
            2 + rotations.calculateTicks(
                plan.placementTarget.rotation,
                ladder.placement(slot).placementTarget.rotation,
            )
        }
        return LadderPlan(
            PlacementAction(
                plan = plan,
                type = MlgPlacementActionType.MLG,
                item = plan.hotbarItemSlot.itemStack.item,
                requiresSneak = plan.interactedBlockIsInteractable,
                ladder = ladder,
            ),
            rotationTicks = rotations.calculateTicks(plan.placementTarget.rotation),
            followUp = followUp,
        )
    }

    private class LadderPlan(val action: PlacementAction, val rotationTicks: Int, val followUp: Int) {
        val ladder: NoFallLadder
            get() = checkNotNull(action.ladder)
    }

    private fun canUseScaffoldingAt(targetPos: BlockPos): Boolean {
        if (targetPos.state?.block === Blocks.SCAFFOLDING || ScaffoldingBlock.getDistance(world, targetPos) >= 7) {
            return false
        }

        // The fall is caught as the player passes through the scaffolding, so placing it is only worth it while the
        // player is still above it
        return player.y >= targetPos.y
    }

    private fun maintainScaffoldingAttempt(): Boolean {
        val targetPos = scaffoldingTarget ?: return false
        val hasTimedOut = player.tickCount - scaffoldingPlacedAtTick >= SCAFFOLDING_ATTEMPT_TIMEOUT_TICKS
        val hasResolved = player.onGround() || player.fallDistance <= playerSafeFallDistance
        val hasPassedTarget = player.y < targetPos.y
        val blockWasRemoved = targetPos.state?.block != Blocks.SCAFFOLDING

        if (hasTimedOut || hasResolved || hasPassedTarget || blockWasRemoved) {
            scaffoldingTarget = null
            return false
        }

        forceSneak = true
        return true
    }

    private val PlacementPlan.interactedBlockIsInteractable: Boolean
        get() {
            val blockState = placementTarget.interactedBlockPos.state ?: return false
            return blockState.block.isInteractable(blockState)
        }

    private fun PlacementPlan.canPlaceBlockItemAtTarget(): Boolean {
        val stack = hotbarItemSlot.itemStack
        val blockItem = stack.item as? BlockItem ?: return true
        val context = BlockPlaceContext(
            player,
            hotbarItemSlot.useHand,
            stack,
            placementTarget.blockHitResult,
        )

        // Beyond where the click lands, the placement state also rejects a spot the block cannot survive in or that
        // an entity obstructs.
        val resolved = context.resolvePlacementAt(targetPos) ?: return false
        return blockItem.getPlacementState(resolved) != null
    }

    private fun PlacementPlan.canPlaceExposedWaterAtTarget(): Boolean {
        val bucketTarget = placementTarget.interactedBlockPos.relative(placementTarget.direction)
        return bucketTarget == targetPos && targetPos.state?.canPlaceStandaloneFluid(Fluids.WATER) == true
    }

    private data class PlacementAction(
        val plan: PlacementPlan,
        val type: MlgPlacementActionType,
        val item: Item,
        val requiresSneak: Boolean,
        val collisionTick: Int? = null,
        val ladder: NoFallLadder? = null,
        /** The keys the entry was planned for, which the player is steered with. */
        val input: DirectionalInput? = null,
    ) {
        fun wasApplied(targetStateBefore: BlockState?): Boolean {
            return wasMlgPlacementApplied(type, item, targetStateBefore, plan.targetPos.state)
        }
    }

}

internal enum class MlgPlacementActionType {
    MLG,
    SCAFFOLDING,
    PICKUP_WATER,
}

/**
 * [FallingPlayer.findCollision] reports zero when the next movement tick lands.
 * Reserve one tick for interaction, plus one for sneak input when it has not reached the player yet.
 */
internal fun shouldPrepareMlgAction(
    collisionTick: Int?,
    rotationTicks: Int,
    requiresSneak: Boolean,
    isSneaking: Boolean,
): Boolean {
    if (collisionTick == null) {
        return true
    }

    val sneakPreparationTicks = if (requiresSneak && !isSneaking) 1 else 0
    return collisionTick <= rotationTicks + 1 + sneakPreparationTicks
}

internal fun wasMlgPlacementApplied(
    type: MlgPlacementActionType,
    item: Item,
    before: BlockState?,
    after: BlockState?,
): Boolean {
    before ?: return false
    after ?: return false

    return when (type) {
        MlgPlacementActionType.PICKUP_WATER -> {
            before.fluidState.isSourceOfType(Fluids.WATER) &&
                !after.fluidState.isSourceOfType(Fluids.WATER)
        }
        MlgPlacementActionType.SCAFFOLDING -> before.block !== Blocks.SCAFFOLDING && after.block === Blocks.SCAFFOLDING
        MlgPlacementActionType.MLG -> when (item) {
            Items.WATER_BUCKET -> {
                !before.fluidState.isSourceOfType(Fluids.WATER) &&
                    after.block === Blocks.WATER && after.fluidState.isSourceOfType(Fluids.WATER)
            }
            Items.POWDER_SNOW_BUCKET -> before.block !== Blocks.POWDER_SNOW && after.block === Blocks.POWDER_SNOW
            Items.LADDER -> before.block !== Blocks.LADDER && after.block === Blocks.LADDER
            is BlockItem -> before.block !== item.block && after.block === item.block
            else -> false
        }
    }
}
