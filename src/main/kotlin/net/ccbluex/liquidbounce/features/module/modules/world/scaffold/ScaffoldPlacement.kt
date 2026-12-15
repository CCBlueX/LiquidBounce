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

import net.ccbluex.liquidbounce.features.module.modules.movement.ModuleFreeze
import net.ccbluex.liquidbounce.features.module.modules.world.ModuleClutch
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.ModuleScaffold.HELD_LOOK_TOLERANCE
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.ModuleScaffold.getTargetedPosition
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.bridging.ScaffoldBridging
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.features.ScaffoldClutchFeature
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.features.ScaffoldDownFeature
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.features.ScaffoldMovementPrediction
import net.ccbluex.liquidbounce.utils.aiming.RotationManager
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.aiming.data.Surface
import net.ccbluex.liquidbounce.utils.aiming.utils.RotationUtil
import net.ccbluex.liquidbounce.utils.block.state
import net.ccbluex.liquidbounce.utils.block.targetfinding.BlockOffsetOptions
import net.ccbluex.liquidbounce.utils.block.targetfinding.BlockPlacementTarget
import net.ccbluex.liquidbounce.utils.block.targetfinding.BlockPlacementTargetFindingOptions
import net.ccbluex.liquidbounce.utils.block.targetfinding.BlockPosOffsets
import net.ccbluex.liquidbounce.utils.block.targetfinding.FaceHandlingOptions
import net.ccbluex.liquidbounce.utils.block.targetfinding.FaceTargetPositionFactory
import net.ccbluex.liquidbounce.utils.block.targetfinding.MidHeightTargetPositionFactory
import net.ccbluex.liquidbounce.utils.block.targetfinding.NearestRotationTargetPositionFactory
import net.ccbluex.liquidbounce.utils.block.targetfinding.PlayerLocationOnPlacement
import net.ccbluex.liquidbounce.utils.block.targetfinding.StabilizedRotationTargetPositionFactory
import net.ccbluex.liquidbounce.utils.block.targetfinding.findBestBlockPlacementTarget
import net.ccbluex.liquidbounce.utils.block.targetfinding.placementTargetClickedBy
import net.ccbluex.liquidbounce.utils.block.targetfinding.surface
import net.ccbluex.liquidbounce.utils.block.targetfinding.verifyClick
import net.ccbluex.liquidbounce.utils.client.player
import net.ccbluex.liquidbounce.utils.entity.leavesBlock
import net.ccbluex.liquidbounce.utils.entity.rotation
import net.ccbluex.liquidbounce.utils.math.geometry.Line
import net.ccbluex.liquidbounce.utils.math.minus
import net.ccbluex.liquidbounce.utils.math.toBlockPos
import net.ccbluex.liquidbounce.utils.raytracing.traceFromPoint
import net.minecraft.SharedConstants
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.entity.Pose
import net.minecraft.world.item.ItemStack
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.Vec3
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max

private const val STALL_TICKS = 3

internal object ScaffoldPlacement {

    private var keptLook: Rotation? = null

    var heldLook: Rotation? = null
        private set

    private var stalledTicks = 0

    private var idleTicks = 0

    var stack: ItemStack = ItemStack.EMPTY

    private val bridging
        get() = ModuleScaffold.bridging.activeMode

    private val throughWalls
        get() = ScaffoldDownFeature.shouldGoDown || bridging.throughWalls

    val isHoldingLook
        get() = keptLook != null && bridging.shouldHoldLook

    fun reset() {
        keptLook = null
        heldLook = null
        stalledTicks = 0
        idleTicks = 0
        ScaffoldBridging.reset()
    }

    fun findPlacementTarget(
        predictedPos: Vec3,
        predictedPose: Pose,
        optimalLine: Line?,
        bestStack: ItemStack,
    ): BlockPlacementTarget? = when {
        ModuleClutch.fall != null -> ScaffoldClutchFeature.findPlacementTarget(bestStack)
        else -> findTarget(predictedPos, predictedPose, optimalLine, bestStack)
    }

    fun aimAt(target: BlockPlacementTarget?): Rotation? = when {
        ModuleClutch.fall != null -> target?.rotation
        bridging.isFacingForward -> player.rotation
        keptLook != null -> keptLook
        target == null -> bridging.waitingLook
        else -> bridging.rotationFor(target)
    }

    fun surfaceFor(target: BlockPlacementTarget): Surface? = when {
        ModuleClutch.fall != null ->
            ScaffoldClutchFeature.surface(target) ?: blockSurface(target, bridging, throughWalls)
        isHoldingLook || bridging.isFacingForward -> null
        else -> blockSurface(target, bridging, throughWalls)
    }

    fun crosshairTarget(target: BlockPlacementTarget?, rotation: Rotation): BlockHitResult? = when {
        ModuleClutch.fall != null -> ScaffoldClutchFeature.hitFor(target, rotation)
        target == null -> null
        else -> target.verifyClick(rotation) ?: target.blockHitResult.takeIf {
            throughWalls && blockSurface(target, bridging, throughWalls).isHitBy(player.eyePosition, rotation)
        }
    }

    fun hitForTarget(target: BlockPlacementTarget?, rotation: Rotation): BlockHitResult? =
        crosshairTarget(target, rotation)?.takeIf(::isValidCrosshairTarget)

    fun aimFrom(pos: Vec3, margin: Float, bestStack: ItemStack): Rotation? {
        val needed = getTargetedPosition(pos.toBlockPos())
        val target = search(pos, needed, Pose.STANDING, ModuleScaffold.currentOptimalLine, bestStack) ?: return null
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

    fun isLiningUp(): Boolean {
        val look = heldLook ?: return false
        val view = RotationManager.currentRotation ?: player.rotation
        val margin = max(HELD_LOOK_TOLERANCE, RotationUtil.gcd.toFloat())
        val moves = RotationManager.lastRotation?.let { view.rotationDeltaLengthTo(it) >= RotationUtil.gcd / 2 } == true
        val delta = view.rotationDeltaTo(look)
        return abs(delta.deltaYaw) > margin || abs(delta.deltaPitch) > margin || moves
    }

    internal fun search(
        position: Vec3,
        needed: BlockPos,
        pose: Pose,
        line: Line?,
        bestStack: ItemStack = stack,
    ): BlockPlacementTarget? {
        val priorityComparator = if (line != null) {
            BlockPlacementTargetFindingOptions.leastBlockDistanceToLine(line)
        } else {
            BlockPlacementTargetFindingOptions.leastBlockDistanceToPos(position)
        }

        val searchOptions = BlockPlacementTargetFindingOptions(
            BlockOffsetOptions(searchedOffsets(), priorityComparator),
            FaceHandlingOptions(facePositionFactory(line), considerFacingAwayFaces = throughWalls),
            stackToPlaceWith = bestStack,
            PlayerLocationOnPlacement(
                position = position,
                pose = pose,
                rotation = heldLook ?: bridging.waitingLook ?: ModuleScaffold.aim ?: RotationManager.serverRotation,
            ),
        )
        val target = findBestBlockPlacementTarget(needed, searchOptions) ?: return null
        val eyes = searchOptions.playerLocationOnPlacement.eyePos
        val held = bridging.heldYaw?.let { target.rotationAtYaw(eyes, it) } ?: return target
        return placementTargetClickedBy(held, eyes, bestStack, listOf(target.placedBlock)) ?: target
    }

    private fun findTarget(
        predictedPos: Vec3,
        predictedPose: Pose,
        optimalLine: Line?,
        bestStack: ItemStack,
    ): BlockPlacementTarget? {
        keptLook = null
        stack = bestStack
        heldLook = bridging.look()
        val start = if (bridging.shouldHoldLook) heldLookPos(predictedPos, optimalLine) else predictedPos
        val line = optimalLine.takeIf { bridging.usesOptimalLine }
        val (best, needed) = findBestTarget(start, predictedPose, optimalLine, line, bestStack) ?: run {
            keptLook = heldLook
            return null
        }
        val look = recommendedLook(bridging) ?: return best

        val positions = if (best.placedBlock == needed) {
            listOf(needed)
        } else {
            Direction.Plane.HORIZONTAL.map(needed::relative) + best.placedBlock
        }
        val isSettled = bridging.shouldHoldLook && !isLiningUp()
        val clicking = if (isSettled) RotationManager.currentRotation ?: player.rotation else look
        val now = validPlacementClickedBy(clicking, player.eyePosition, bestStack, positions)
        val isWaiting = now == null && player.onGround()
        val moved = hypot(player.x - player.xo, player.z - player.zo)
        val input = ModuleScaffold.rawInput
        stalledTicks = when {
            !isWaiting -> 0
            input.isMoving && moved < 0.05 && player.leavesBlock(input) -> STALL_TICKS
            moved < 0.01 -> stalledTicks + 1
            else -> 0
        }
        idleTicks = if (isWaiting && isSettled) idleTicks + 1 else 0
        keptLook = look.takeIf {
            now != null || shouldKeepLook(bridging, look, bestStack, positions, stalledTicks, idleTicks)
        }
        return now ?: best
    }

}

internal fun validPlacementClickedBy(
    rotation: Rotation,
    eyes: Vec3,
    stack: ItemStack,
    positions: Collection<BlockPos>,
): BlockPlacementTarget? = placementTargetClickedBy(rotation, eyes, stack, positions)
    ?.takeIf { isValidCrosshairTarget(it.blockHitResult) }

private fun isValidCrosshairTarget(rayTraceResult: BlockHitResult): Boolean {
    val diff = rayTraceResult.location - player.eyePosition
    val side = rayTraceResult.direction
    if (side.axis != Direction.Axis.Y) {
        val dist = if (side == Direction.NORTH || side == Direction.SOUTH) diff.z else diff.x
        if (abs(dist) < ModuleScaffold.minDist) {
            return false
        }
    }
    return true
}

private fun blockSurface(target: BlockPlacementTarget, bridging: ScaffoldBridging, throughWalls: Boolean) =
    if (bridging.aimsAtBlockBox) {
        Surface(AABB(target.placedBlock), throughWalls = true)
    } else {
        target.surface(throughWalls)
    }

private fun recommendedLook(bridging: ScaffoldBridging): Rotation? {
    if (bridging.shouldHoldLook) {
        return ScaffoldPlacement.heldLook
    }
    val view = RotationManager.currentRotation ?: player.rotation
    return ModuleScaffold.aim?.takeIf { aim -> view.rotationDeltaLengthTo(aim) > RotationUtil.gcd } ?: view
}

private fun shouldKeepLook(
    bridging: ScaffoldBridging,
    look: Rotation,
    stack: ItemStack,
    positions: List<BlockPos>,
    stalledTicks: Int,
    idleTicks: Int,
) = if (bridging.shouldHoldLook) {
    (player.onGround() || ModuleScaffold.isHopping) &&
        stalledTicks < STALL_TICKS &&
        idleTicks < SharedConstants.TICKS_PER_SECOND
} else {
    ScaffoldEdgeSafety.canPlaceSoon(listOf(look), stack, positions)
}

private fun findBestTarget(
    start: Vec3,
    pose: Pose,
    optimalLine: Line?,
    searchLine: Line?,
    bestStack: ItemStack,
): Pair<BlockPlacementTarget, BlockPos>? {
    val bridging = ModuleScaffold.bridging.activeMode
    if (!bridging.canFindTarget) {
        return null
    }
    for (position in bridging.candidatePositions(start, optimalLine)) {
        val needed = getTargetedPosition(position.toBlockPos())
        val found = ScaffoldPlacement.search(position, needed, pose, searchLine, bestStack)
        if (found != null) {
            return found to needed
        }
    }
    return null
}

private fun heldLookPos(predictedPos: Vec3, line: Line?): Vec3 {
    if (line == null || getTargetedPosition(predictedPos.toBlockPos()).state?.isAir != false) {
        return predictedPos
    }
    return ScaffoldMovementPrediction.getFallOffPositionOnLine(line) ?: predictedPos
}

private fun searchedOffsets() = when {
    ModuleFreeze.running -> BlockPosOffsets.FULL.offsets
    else -> ModuleScaffold.bridging.activeMode.searchedOffsets
        ?: if (ScaffoldDownFeature.shouldGoDown) BlockPosOffsets.DOWN.offsets else BlockPosOffsets.NORMAL.offsets
}

private fun facePositionFactory(line: Line?): FaceTargetPositionFactory {
    val bridging = ModuleScaffold.bridging.activeMode
    return when {
        bridging.shouldHoldLook -> NearestRotationTargetPositionFactory
        bridging.usesMidHeightFace -> MidHeightTargetPositionFactory
        else -> StabilizedRotationTargetPositionFactory(line)
    }
}
