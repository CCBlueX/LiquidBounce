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
import net.ccbluex.liquidbounce.utils.entity.fromClientPlayer
import net.ccbluex.liquidbounce.utils.entity.wouldBeCloseToFallOff
import net.ccbluex.liquidbounce.utils.kotlin.EventPriorityConvention
import net.ccbluex.liquidbounce.utils.math.toRadians
import net.ccbluex.liquidbounce.utils.movement.DirectionalInput
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import kotlin.math.cos
import kotlin.math.sin

object ScaffoldBridgingAndromeda : ScaffoldBridging("Andromeda") {

    private val jumpDelay by intRange("JumpDelay", 0..0, 0..20, "ticks")
    private var nextJumpAt = 0
    private var hasStartedCeiling = false
    private var missingCeilingTicks = 0
    private var pillarBase: BlockPos? = null
    private var ceilingOrigin: BlockPos? = null
    private var pillarTicks = 0

    val prepareTarget: BlockPos?
        get() = if (running) nextPrepareBlock() else null

    val isPreparingCeiling: Boolean
        get() = running && pillarBase != null

    val isBuildingCeiling: Boolean
        get() = running && !isPreparingCeiling && !hasCeiling &&
            (hasStartedCeiling || hasNearbyCeiling(player.blockPosition())) &&
            !player.blockPosition().below().stateOrEmpty.isAir

    val placementPos: Vec3?
        get() = player.position().takeIf { isBuildingCeiling || isPreparingCeiling }

    override val isFacingForward: Boolean
        get() = running && !isPreparingCeiling && ModuleScaffold.currentTarget == null

    override val canClickUnseen: Boolean
        get() = !running

    private val hasCeiling: Boolean
        get() = !player.blockPosition().above(2).collisionShape.isEmpty

    private val canSwing: Boolean
        get() = ScaffoldRotationValueGroup.calculateTicks(Rotation(0f, 80f), from = Rotation(0f, -80f)) <= 2

    override fun enable() {
        resetState()
    }

    override fun disable() {
        resetState()
    }

    private fun resetState() {
        nextJumpAt = 0
        hasStartedCeiling = false
        missingCeilingTicks = 0
        pillarBase = null
        ceilingOrigin = null
        pillarTicks = 0
    }

    @Suppress("unused")
    private val movementInputHandler = handler<MovementInputEvent>(
        priority = EventPriorityConvention.MODEL_STATE
    ) { event ->
        val origin = player.blockPosition()
        updateCeilingState(origin)

        if (pillarBase != null) {
            handlePillarInput(event)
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
        val currentPillar = pillarBase
        val currentOrigin = ceilingOrigin
        if (currentPillar != null && currentOrigin != null) {
            pillarTicks++
            if (isPillarFinishedOrInvalid(currentPillar, currentOrigin)) {
                pillarBase = null
                ceilingOrigin = null
                pillarTicks = 0
            }
        }

        if (hasCeiling) {
            hasStartedCeiling = true
            missingCeilingTicks = 0
        } else if (hasNearbyCeiling(origin)) {
            missingCeilingTicks = 0
        } else if (hasStartedCeiling && pillarBase == null) {
            missingCeilingTicks++
            if (missingCeilingTicks >= 4) {
                hasStartedCeiling = false
                missingCeilingTicks = 0
            }
        }
    }

    private fun isPillarFinishedOrInvalid(base: BlockPos, origin: BlockPos): Boolean {
        if (!origin.above(2).collisionShape.isEmpty || hasCeiling) {
            return true
        }
        return ModuleScaffold.blockCount <= 0 ||
            pillarTicks > 80 ||
            base.below().collisionShape.isEmpty ||
            player.boundingBox.intersects(AABB(base).expandTowards(0.0, 1.0, 0.0)) ||
            player.y < origin.y - 0.5 ||
            player.position().subtract(Vec3.atCenterOf(origin)).horizontalDistance() > 1.5
    }

    private fun handlePillarInput(event: MovementInputEvent) {
        val base = pillarBase ?: return
        event.directionalInput = DirectionalInput.NONE
        if (player.onGround() && !base.above(1).collisionShape.isEmpty && base.above(2).collisionShape.isEmpty &&
            player.deltaMovement.horizontalDistance() < 0.01
        ) {
            event.jump = true
        }
    }

    private fun tryStartPillar(origin: BlockPos, event: MovementInputEvent) {
        val chosen = choosePillar(origin) ?: return
        event.directionalInput = DirectionalInput.NONE
        if (player.deltaMovement.horizontalDistance() < 0.05) {
            pillarBase = chosen
            ceilingOrigin = origin
            pillarTicks = 0
        }
    }

    private fun nextPrepareBlock(): BlockPos? {
        val base = pillarBase ?: return null
        val origin = ceilingOrigin ?: return null
        val step = listOf(base, base.above(1), base.above(2), origin.above(2))
            .firstOrNull { it.collisionShape.isEmpty }
            ?: return null
        return step.takeUnless { player.boundingBox.intersects(AABB(it)) }
    }

    private fun choosePillar(origin: BlockPos): BlockPos? {
        if (!origin.above(2).stateOrEmpty.canBeReplaced()) {
            return null
        }
        val yaw = (movement() ?: player.yRot).toDouble().toRadians()
        val forwardX = -sin(yaw)
        val forwardZ = cos(yaw)
        return Direction.Plane.HORIZONTAL
            .map { dir -> dir to dir.stepX * forwardX + dir.stepZ * forwardZ }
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

    @Suppress("unused")
    private val afterJumpHandler = handler<PlayerAfterJumpEvent> {
        nextJumpAt = player.tickCount + jumpDelay.random()
    }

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
