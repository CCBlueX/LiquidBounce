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
package net.ccbluex.liquidbounce.features.module.modules.world.scaffold.bridging

import net.ccbluex.agent.simulation.SimulatedPlayer
import net.ccbluex.liquidbounce.event.events.MovementInputEvent
import net.ccbluex.liquidbounce.event.events.PlayerAfterJumpEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.ModuleScaffold
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.ModuleScaffold.ScaffoldRotationValueGroup
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.block.collisionShape
import net.ccbluex.liquidbounce.utils.block.stateOrEmpty
import net.ccbluex.liquidbounce.utils.block.targetfinding.BlockPosOffsets
import net.ccbluex.liquidbounce.utils.client.player
import net.ccbluex.liquidbounce.utils.entity.fromClientPlayer
import net.ccbluex.liquidbounce.utils.entity.wouldBeCloseToFallOff
import net.ccbluex.liquidbounce.utils.kotlin.EventPriorityConvention
import net.ccbluex.liquidbounce.utils.movement.DirectionalInput
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.Vec3i
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3

object ScaffoldBridgingAndromeda : ScaffoldBridging("Andromeda") {

    private sealed interface CeilingState {
        data object Idle : CeilingState
        data class Active(val missingTicks: Int = 0) : CeilingState
        data class PreparingPillar(val base: BlockPos, val origin: BlockPos, val ticks: Int = 0) : CeilingState {
            fun nextBlock(): BlockPos? {
                val step = listOf(base, base.above(1), base.above(2), origin.above(2))
                    .firstOrNull { it.collisionShape.isEmpty }
                    ?: return null
                return step.takeUnless { player.boundingBox.intersects(AABB(it)) }
            }
        }
    }

    private val jumpDelay by intRange("JumpDelay", 0..0, 0..20, "ticks")
    private var nextJumpAt = 0
    private var state: CeilingState = CeilingState.Idle

    private val prepareTarget: BlockPos?
        get() = if (running) (state as? CeilingState.PreparingPillar)?.nextBlock() else null

    private val isPreparingCeiling: Boolean
        get() = running && state is CeilingState.PreparingPillar

    private val isBuildingCeiling: Boolean
        get() = running && state !is CeilingState.PreparingPillar && !hasCeiling &&
            (state is CeilingState.Active || hasNearbyCeiling(player.blockPosition())) &&
            !player.blockPosition().below().stateOrEmpty.isAir

    private val hasCeiling: Boolean
        get() = !player.blockPosition().above(2).collisionShape.isEmpty

    private val canSwing: Boolean
        get() = ScaffoldRotationValueGroup.calculateTicks(Rotation(0f, 80f), from = Rotation(0f, -80f)) <= 2

    override val isFacingForward: Boolean
        get() = running && !isPreparingCeiling && ModuleScaffold.currentTarget == null

    override val canClickUnseen: Boolean
        get() = !running

    override val usesOptimalLine: Boolean
        get() = !isBuildingCeiling && !isPreparingCeiling

    override val canFindTarget: Boolean
        get() = !isPreparingCeiling || prepareTarget != null

    override val searchedOffsets: List<Vec3i>?
        get() = when {
            isPreparingCeiling -> BlockPosOffsets.NO_OFFSET.offsets
            isBuildingCeiling -> BlockPosOffsets.DOWN.offsets
            else -> null
        }

    override fun enable() {
        onReset()
    }

    override fun disable() {
        onReset()
    }

    override fun onReset() {
        nextJumpAt = 0
        state = CeilingState.Idle
    }

    override fun placementPos(aimAt: (Vec3, Float) -> Rotation?): Vec3? =
        player.position().takeIf { isBuildingCeiling || isPreparingCeiling }

    override fun targetedPosition(blockPos: BlockPos, defaultTarget: BlockPos, isJumpingInPlace: Boolean): BlockPos =
        prepareTarget ?: blockPos.offset(0, 3, 0).takeIf { isBuildingCeiling } ?: defaultTarget

    override fun canJumpAtEdge(input: DirectionalInput): Boolean = false

    @Suppress("unused")
    private val movementInputHandler = handler<MovementInputEvent>(
        priority = EventPriorityConvention.MODEL_STATE
    ) { event ->
        val origin = player.blockPosition()
        updateCeilingState(origin)

        val preparing = state as? CeilingState.PreparingPillar
        if (preparing != null) {
            handlePillarInput(preparing.base, event)
            return@handler
        }

        if (!player.onGround()) {
            return@handler
        }

        if (hasCeiling) {
            if (event.directionalInput.isMoving && canSwing && player.tickCount >= nextJumpAt &&
                landsOnFloor(event.directionalInput)
            ) {
                event.jump = true
            }
            return@handler
        }

        if (isBuildingCeiling) {
            val target = ModuleScaffold.currentTarget
            if (target != null && target.placedBlock.y > player.blockY) {
                event.directionalInput = DirectionalInput.NONE
            }
            return@handler
        }

        if (ModuleScaffold.blockCount > 0 && !origin.below().collisionShape.isEmpty) {
            tryStartPillar(origin, event)
        }
    }

    private fun updateCeilingState(origin: BlockPos) {
        val current = state
        if (current is CeilingState.PreparingPillar) {
            val next = current.copy(ticks = current.ticks + 1)
            state = if (isPillarFinishedOrInvalid(next.base, next.origin, next.ticks, hasCeiling)) {
                if (hasCeiling) CeilingState.Active() else CeilingState.Idle
            } else {
                next
            }
            return
        }

        state = when {
            hasCeiling -> CeilingState.Active()
            hasNearbyCeiling(origin) -> if (current is CeilingState.Active) CeilingState.Active() else current
            current is CeilingState.Active -> {
                val missing = current.missingTicks + 1
                if (missing >= 4) CeilingState.Idle else CeilingState.Active(missing)
            }
            else -> current
        }
    }

    private fun handlePillarInput(base: BlockPos, event: MovementInputEvent) {
        event.directionalInput = DirectionalInput.NONE
        if (player.onGround() && !base.above(1).collisionShape.isEmpty && base.above(2).collisionShape.isEmpty &&
            player.deltaMovement.horizontalDistance() < 0.01
        ) {
            event.jump = true
        }
    }

    private fun tryStartPillar(origin: BlockPos, event: MovementInputEvent) {
        val chosen = choosePillar(origin, movement() ?: player.yRot) ?: return
        event.directionalInput = DirectionalInput.NONE
        if (player.deltaMovement.horizontalDistance() < 0.05) {
            state = CeilingState.PreparingPillar(chosen, origin)
        }
    }

    @Suppress("unused")
    private val afterJumpHandler = handler<PlayerAfterJumpEvent> {
        nextJumpAt = player.tickCount + jumpDelay.random()
    }

}

private fun isPillarFinishedOrInvalid(base: BlockPos, origin: BlockPos, ticks: Int, hasCeiling: Boolean): Boolean {
    if (!origin.above(2).collisionShape.isEmpty || hasCeiling) {
        return true
    }
    return ModuleScaffold.blockCount <= 0 ||
        ticks > 80 ||
        base.below().collisionShape.isEmpty ||
        player.boundingBox.intersects(AABB(base).expandTowards(0.0, 1.0, 0.0)) ||
        player.y < origin.y - 0.5 ||
        player.position().subtract(Vec3.atCenterOf(origin)).horizontalDistance() > 1.5
}

private fun choosePillar(origin: BlockPos, yaw: Float): BlockPos? {
    if (!origin.above(2).stateOrEmpty.canBeReplaced()) {
        return null
    }
    val forward = Vec3.directionFromRotation(0f, yaw)
    return Direction.Plane.HORIZONTAL
        .map { dir -> dir to dir.stepX * forward.x + dir.stepZ * forward.z }
        .filter { (_, dot) -> dot <= 0.1 }
        .sortedBy { (_, dot) -> dot }
        .map { (dir, _) -> origin.relative(dir) }
        .firstOrNull(::canPlacePillar)
}

private fun canPlacePillar(base: BlockPos): Boolean {
    if (base.below().collisionShape.isEmpty) {
        return false
    }
    if (player.boundingBox.intersects(AABB(base).expandTowards(0.0, 1.0, 0.0).inflate(0.05, 0.0, 0.05))) {
        return false
    }
    return (0..2).all { offset ->
        val pos = base.above(offset)
        !pos.collisionShape.isEmpty || pos.stateOrEmpty.canBeReplaced()
    }
}

private fun landsOnFloor(input: DirectionalInput): Boolean {
    val simulation = SimulatedPlayer.fromClientPlayer(input, jump = true)
    repeat(10) {
        simulation.tick()
        if (simulation.onGround()) {
            return !player.wouldBeCloseToFallOff(simulation.position())
        }
    }
    return false
}

private fun hasNearbyCeiling(origin: BlockPos): Boolean {
    val top = origin.above(2)
    for (dx in -1..1) {
        for (dz in -1..1) {
            if (!top.offset(dx, 0, dz).collisionShape.isEmpty) {
                return true
            }
        }
    }
    return false
}
