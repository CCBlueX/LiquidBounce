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
import net.ccbluex.liquidbounce.features.module.modules.movement.ModuleFreeze
import net.ccbluex.liquidbounce.features.module.modules.movement.ModuleSafeWalk
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.ModuleScaffold.getTargetedPosition
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.ModuleScaffold.isValidCrosshairTarget
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.bridging.ScaffoldBridging
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.bridging.ScaffoldBridgingAndromeda
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.bridging.ScaffoldBridgingBackward
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.bridging.ScaffoldBridgingForward
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.bridging.ScaffoldBridgingTelly
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.features.ScaffoldDownFeature
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.features.ScaffoldMovementPrediction
import net.ccbluex.liquidbounce.utils.aiming.RotationManager
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.aiming.data.Surface
import net.ccbluex.liquidbounce.utils.aiming.utils.RotationUtil
import net.ccbluex.liquidbounce.utils.aiming.utils.RotationUtil.angleDifference
import net.ccbluex.liquidbounce.utils.block.outlineShape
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
import net.ccbluex.liquidbounce.utils.entity.fromClientPlayer
import net.ccbluex.liquidbounce.utils.entity.rotation
import net.ccbluex.liquidbounce.utils.entity.wouldBeCloseToFallOff
import net.ccbluex.liquidbounce.utils.math.geometry.Line
import net.ccbluex.liquidbounce.utils.math.toBlockPos
import net.ccbluex.liquidbounce.utils.movement.DirectionalInput
import net.ccbluex.liquidbounce.utils.raytracing.traceFromPlayer
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.entity.Pose
import net.minecraft.world.item.ItemStack
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import kotlin.math.abs
import kotlin.math.hypot

private const val FACE_MARGIN = 0.03

private const val HOLD_TICKS = 3

private const val STALL_TICKS = 3

internal object ScaffoldPlacement {

    private var keptLook: Rotation? = null

    var heldLook: Rotation? = null
        private set

    private var stalledTicks = 0

    private var idleTicks = 0

    private var stack = ItemStack.EMPTY

    private val bridging
        get() = ModuleScaffold.bridging.activeMode

    private val throughWalls
        get() = ScaffoldDownFeature.shouldGoDown || ScaffoldBridgingForward.isSelected

    fun reset() {
        keptLook = null
        heldLook = null
        stalledTicks = 0
        idleTicks = 0
        ScaffoldBridging.reset()
    }

    fun findTarget(
        predictedPos: Vec3,
        predictedPose: Pose,
        optimalLine: Line?,
        bestStack: ItemStack,
    ): BlockPlacementTarget? {
        keptLook = null
        stack = bestStack
        heldLook = bridging.look()
        val start = if (bridging.shouldHoldLook) heldLookPos(predictedPos, optimalLine) else predictedPos
        val line = optimalLine.takeUnless {
            ScaffoldBridgingAndromeda.isBuildingCeiling || ScaffoldBridgingAndromeda.isPreparingCeiling
        }
        val (best, needed) = findBestTarget(start, predictedPose, optimalLine, line) ?: run {
            keptLook = heldLook
            return null
        }
        val look = recommendedLook() ?: return best

        val positions = if (best.placedBlock == needed) {
            listOf(needed)
        } else {
            Direction.Plane.HORIZONTAL.map(needed::relative) + best.placedBlock
        }
        val isSettled = bridging.shouldHoldLook && !ModuleScaffold.isLiningUp()
        val clicking = if (isSettled) RotationManager.currentRotation ?: player.rotation else look
        val now = placementTargetClickedBy(clicking, player.eyePosition, bestStack, positions)
            ?.takeIf { isValidCrosshairTarget(it.blockHitResult) }
        val isWaiting = now == null && player.onGround()
        val moved = hypot(player.x - player.xo, player.z - player.zo)
        val input = ModuleScaffold.rawInput
        stalledTicks = when {
            !isWaiting -> 0
            input.isMoving && moved < 0.05 && ModuleSafeWalk.leavesBlock(input) -> STALL_TICKS
            moved < 0.01 -> stalledTicks + 1
            else -> 0
        }
        idleTicks = if (isWaiting && isSettled) idleTicks + 1 else 0
        keptLook = look.takeIf { now != null || shouldKeepLook(look, bestStack, positions) }
        return now ?: best
    }

    fun search(position: Vec3, needed: BlockPos, pose: Pose, line: Line?): BlockPlacementTarget? {
        val priorityComparator = if (line != null) {
            BlockPlacementTargetFindingOptions.leastBlockDistanceToLine(line)
        } else {
            BlockPlacementTargetFindingOptions.leastBlockDistanceToPos(position)
        }

        val searchOptions = BlockPlacementTargetFindingOptions(
            BlockOffsetOptions(searchedOffsets(), priorityComparator),
            FaceHandlingOptions(facePositionFactory(line), considerFacingAwayFaces = throughWalls),
            stackToPlaceWith = stack,
            PlayerLocationOnPlacement(
                position = position,
                pose = pose,
                rotation = heldLook ?: ScaffoldBridgingTelly.waitingLook() ?: ModuleScaffold.aim
                    ?: RotationManager.serverRotation,
            ),
        )
        val target = findBestBlockPlacementTarget(needed, searchOptions) ?: return null
        val eyes = searchOptions.playerLocationOnPlacement.eyePos
        val held = ScaffoldBridgingTelly.heldYaw?.let { target.rotationAtYaw(eyes, it) } ?: return target
        return placementTargetClickedBy(held, eyes, stack, listOf(target.placedBlock)) ?: target
    }

    private fun recommendedLook(): Rotation? {
        if (bridging.shouldHoldLook) {
            return heldLook
        }

        val view = RotationManager.currentRotation ?: player.rotation
        return ModuleScaffold.aim?.takeIf { aim -> view.rotationDeltaLengthTo(aim) > RotationUtil.gcd } ?: view
    }

    private fun shouldKeepLook(look: Rotation, stack: ItemStack, positions: List<BlockPos>) =
        if (bridging.shouldHoldLook) {
            (player.onGround() || ModuleScaffold.isHopping) && stalledTicks < STALL_TICKS && idleTicks < 20
        } else {
            canPlaceSoon(listOf(look), stack, positions)
        }

    private fun canPlaceSoon(
        rotations: List<Rotation>,
        stack: ItemStack,
        positions: List<BlockPos>,
        simulation: SimulatedPlayer =
            SimulatedPlayer.fromClientPlayer(SimulatedInput.fromClientPlayer(DirectionalInput(player.input))),
        ticks: Int = HOLD_TICKS,
        safely: Boolean = false,
        checkClick: Boolean = false,
    ): Boolean {
        for (tick in 1..ticks) {
            simulation.tick()
            if (!simulation.onGround()) {
                return false
            }
            if (checkClick && !ModuleScaffold.willClickAt(tick)) {
                continue
            }
            val places = rotations.all { rotation ->
                val placement = placementTargetClickedBy(rotation, simulation.eyePosition, stack, positions)
                    ?.takeIf { isValidCrosshairTarget(it.blockHitResult) }
                    ?: return@all false
                val inside = !safely || placement.isWellInsideFace()
                inside && (!checkClick || canStandAt(simulation.position(), placement.placedBlock))
            }
            if (places) {
                return true
            }
        }
        return false
    }

    fun canPlaceInTime(
        target: BlockPlacementTarget,
        rotation: Rotation,
        input: DirectionalInput,
        requireMargin: Boolean = true,
    ): Boolean {
        val aim = ModuleScaffold.aim ?: return false
        val held = rotation.rotationDeltaLengthTo(aim) <= RotationUtil.gcd
        if (!held && !isHoldingLook) {
            return false
        }
        val isSettled = held || ModuleScaffold.hasStarted ||
            abs(angleDifference(rotation.yaw, aim.yaw)) <= 0.45f && abs(rotation.pitch - aim.pitch) <= 0.45f
        if (!isSettled) {
            return false
        }
        val jumps = player.input.keyPresses.jump && ModuleScaffold.canPlaceInAir
        val simulation = SimulatedPlayer.fromClientPlayer(input, jumps)
        val rotations = if (held) listOf(rotation) else listOf(rotation, aim)
        val ticks = if (requireMargin && ModuleScaffold.hasStarted) HOLD_TICKS else 1
        return canPlaceSoon(
            rotations,
            stack,
            listOf(target.placedBlock),
            simulation,
            ticks,
            safely = requireMargin,
            checkClick = true,
        )
    }

    fun canPlaceInJump(target: BlockPlacementTarget, rotation: Rotation, input: DirectionalInput): Boolean {
        val simulation = SimulatedPlayer.fromClientPlayer(input, jump = true)
        simulation.tick()
        val places = placementTargetClickedBy(rotation, simulation.eyePosition, stack, listOf(target.placedBlock))
            ?.takeIf { isValidCrosshairTarget(it.blockHitResult) }
            ?.isWellInsideFace() == true
        if (!places) {
            return false
        }
        simulation.input = SimulatedInput(DirectionalInput.NONE.toInput().toAgent())
        val reach = rotation.directionVector.scale(player.blockInteractionRange())
        val below = AABB(target.placedBlock).inflate(-FACE_MARGIN, 0.0, -FACE_MARGIN)
        var meetsTop = false
        repeat(8) {
            simulation.tick()
            val eyes = simulation.eyePosition
            val isAbove = simulation.position().y > below.maxY + 1
            val hit = below.clip(eyes, eyes.add(reach)).orElse(null)
            meetsTop = meetsTop || isAbove && hit != null && hit.y > below.maxY - 1.0E-4
        }
        return meetsTop && canStandAt(simulation.position(), target.placedBlock.above())
    }

    fun rotation(target: BlockPlacementTarget?): Rotation? {
        if (bridging.isFacingForward) {
            return player.rotation
        }

        keptLook?.let { return it }
        if (target == null) {
            return ScaffoldBridgingTelly.waitingLook()
        }
        if (ScaffoldBridgingForward.isSelected) {
            return Rotation.lookingAt(Vec3.atCenterOf(target.placedBlock), player.eyePosition)
        }
        val isHidden = bridging === ScaffoldBridgingBackward &&
            traceFromPlayer(rotation = target.rotation).let { raycast ->
                raycast.type != HitResult.Type.BLOCK || raycast.blockPos != target.interactedBlockPos
            }
        return target.rotation.takeUnless { isHidden }
    }

    val isHoldingLook
        get() = keptLook != null && bridging.shouldHoldLook

    fun surface(target: BlockPlacementTarget) = if (ScaffoldBridgingForward.isSelected) {
        Surface(AABB(target.placedBlock), throughWalls = true)
    } else {
        target.surface(throughWalls)
    }

    fun hitFor(target: BlockPlacementTarget?, rotation: Rotation): BlockHitResult? {
        target ?: return null
        return target.verifyClick(rotation) ?: target.blockHitResult.takeIf {
            throughWalls && surface(target).isHitBy(player.eyePosition, rotation)
        }
    }

}

private fun findBestTarget(
    start: Vec3,
    pose: Pose,
    optimalLine: Line?,
    searchLine: Line?,
): Pair<BlockPlacementTarget, BlockPos>? {
    if (ScaffoldBridgingAndromeda.isPreparingCeiling && ScaffoldBridgingAndromeda.prepareTarget == null) {
        return null
    }
    for (position in ScaffoldBridgingForward.positions(start, optimalLine)) {
        val needed = getTargetedPosition(position.toBlockPos())
        val found = ScaffoldPlacement.search(position, needed, pose, searchLine)
        if (found != null) {
            return found to needed
        }
    }
    return null
}

private fun BlockPlacementTarget.isWellInsideFace(): Boolean {
    val bounds = interactedBlockPos.outlineShape.bounds()
    val local = blockHitResult.location.subtract(Vec3.atLowerCornerOf(interactedBlockPos))
    return Direction.Axis.entries.all { axis ->
        axis == direction.axis ||
            local.get(axis) in bounds.min(axis) + FACE_MARGIN..bounds.max(axis) - FACE_MARGIN
    }
}

private fun canStandAt(position: Vec3, placed: BlockPos): Boolean {
    if (!player.wouldBeCloseToFallOff(position)) {
        return true
    }
    val feet = player.dimensions.makeBoundingBox(position).inflate(-0.05, 0.0, -0.05).move(0.0, -0.5, 0.0)
    return feet.intersects(AABB(placed))
}

private fun heldLookPos(predictedPos: Vec3, line: Line?): Vec3 {
    if (line == null || getTargetedPosition(predictedPos.toBlockPos()).state?.isAir != false) {
        return predictedPos
    }
    return ScaffoldMovementPrediction.getFallOffPositionOnLine(line) ?: predictedPos
}

private fun searchedOffsets() = when {
    ModuleFreeze.running -> BlockPosOffsets.FULL.offsets
    ScaffoldBridgingAndromeda.isPreparingCeiling -> BlockPosOffsets.NO_OFFSET.offsets
    ScaffoldDownFeature.shouldGoDown || ScaffoldBridgingTelly.isPlacingInAir ||
        ScaffoldBridgingAndromeda.isBuildingCeiling -> BlockPosOffsets.DOWN.offsets
    else -> BlockPosOffsets.NORMAL.offsets
}

private fun facePositionFactory(line: Line?): FaceTargetPositionFactory {
    val bridging = ModuleScaffold.bridging.activeMode
    return when {
        bridging.shouldHoldLook -> NearestRotationTargetPositionFactory
        bridging === ScaffoldBridgingTelly && ModuleScaffold.canPlaceInAir -> MidHeightTargetPositionFactory
        else -> StabilizedRotationTargetPositionFactory(line)
    }
}
