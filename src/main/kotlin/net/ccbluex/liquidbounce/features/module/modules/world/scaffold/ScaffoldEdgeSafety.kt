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
import net.ccbluex.liquidbounce.features.module.modules.world.ModuleClutch
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.ModuleScaffold.ScaffoldRotationValueGroup
import net.ccbluex.liquidbounce.utils.aiming.RotationManager
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.aiming.utils.RotationUtil
import net.ccbluex.liquidbounce.utils.block.targetfinding.BlockPlacementTarget
import net.ccbluex.liquidbounce.utils.block.targetfinding.isWellInsideFace
import net.ccbluex.liquidbounce.utils.client.player
import net.ccbluex.liquidbounce.utils.entity.canStandAt
import net.ccbluex.liquidbounce.utils.entity.fromClientPlayer
import net.ccbluex.liquidbounce.utils.entity.rotation
import net.ccbluex.liquidbounce.utils.entity.wouldBeCloseToFallOff
import net.ccbluex.liquidbounce.utils.movement.DirectionalInput
import net.minecraft.core.BlockPos
import net.minecraft.world.item.ItemStack
import net.minecraft.world.phys.AABB
import kotlin.math.abs

internal const val FACE_MARGIN = 0.03

internal const val HOLD_TICKS = 3

internal object ScaffoldEdgeSafety {

    fun canPlaceSoon(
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
            if (checkClick && !ModuleScaffold.clicker.willClickAt(tick)) {
                continue
            }
            val places = rotations.all { rotation ->
                val placement = validPlacementClickedBy(
                    rotation,
                    simulation.eyePosition,
                    stack,
                    positions,
                ) ?: return@all false
                val inside = !safely || placement.isWellInsideFace(FACE_MARGIN)
                inside && (!checkClick || player.canStandAt(simulation.position(), placement.placedBlock))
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
        if (!held && !ScaffoldPlacement.isHoldingLook) {
            return false
        }
        val delta = rotation.rotationDeltaTo(aim)
        val isSettled = held || ModuleScaffold.hasStarted ||
            abs(delta.deltaYaw) <= 0.45f && abs(delta.deltaPitch) <= 0.45f
        if (!isSettled) {
            return false
        }
        val jumps = player.input.keyPresses.jump && ModuleScaffold.canPlaceInAir
        val simulation = SimulatedPlayer.fromClientPlayer(input, jumps)
        val rotations = if (held) listOf(rotation) else listOf(rotation, aim)
        val ticks = if (requireMargin && ModuleScaffold.hasStarted) HOLD_TICKS else 1
        return canPlaceSoon(
            rotations = rotations,
            stack = ScaffoldPlacement.stack,
            positions = listOf(target.placedBlock),
            simulation = simulation,
            ticks = ticks,
            safely = requireMargin,
            checkClick = true,
        )
    }

    fun canPlaceInJump(target: BlockPlacementTarget, rotation: Rotation, input: DirectionalInput): Boolean {
        val simulation = SimulatedPlayer.fromClientPlayer(input, jump = true)
        simulation.tick()
        val places = validPlacementClickedBy(
            rotation,
            simulation.eyePosition,
            ScaffoldPlacement.stack,
            listOf(target.placedBlock),
        )?.isWellInsideFace(FACE_MARGIN) == true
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
        return meetsTop && player.canStandAt(simulation.position(), target.placedBlock.above())
    }

    fun missesPlacement(input: DirectionalInput): Boolean {
        val target = ModuleScaffold.currentTarget
        if (ModuleScaffold.blockCount <= 0 || target == null || !ModuleScaffold.clicker.willClickAt(1)) {
            return true
        }
        if (ScaffoldRotationValueGroup.isPacket) {
            return ScaffoldPlacement.aimAt(target)?.let { ScaffoldPlacement.hitForTarget(target, it) } == null
        }
        val view = RotationManager.currentRotation ?: player.rotation
        if (ScaffoldPlacement.isLiningUp() || !ModuleScaffold.isAimed) {
            return true
        }
        val isResting = ModuleScaffold.aim?.let { view.rotationDeltaLengthTo(it) <= RotationUtil.gcd } == true
        if (isResting && ModuleScaffold.canClickUnseen && ScaffoldPlacement.hitForTarget(target, view) != null) {
            val stillHits = ModuleClutch.fall != null || ModuleScaffold.bridging.activeMode.isExpanding ||
                canPlaceInTime(target, view, input, requireMargin = false)
            if (stillHits) {
                return false
            }
        }
        if (ModuleClutch.fall != null || ModuleScaffold.bridging.activeMode.isExpanding) {
            return true
        }
        val promisedTarget = target.takeIf { canPlaceInTime(it, view, input) }
        ModuleScaffold.promised = promisedTarget
        return promisedTarget == null
    }

    fun canJumpAtEdge(input: DirectionalInput): Boolean {
        if (!ModuleScaffold.hasStarted || ModuleScaffold.blockCount < 3 || ScaffoldPlacement.isLiningUp()) {
            return false
        }
        val bridging = ModuleScaffold.bridging.activeMode
        bridging.canJumpAtEdge(input)?.let { return it }
        return when {
            ModuleScaffold.canPlaceInAir -> true
            else -> !ModuleScaffold.isSameYEnabled && bridging.shouldHoldLook && ModuleScaffold.currentTarget?.let {
                canPlaceInJump(it, RotationManager.currentRotation ?: player.rotation, input)
            } == true
        }
    }

    fun landsOffBridge(input: DirectionalInput, bridgeY: Double = player.y): Boolean {
        val isSteady = RotationManager.currentRotation == null ||
            ScaffoldPlacement.heldLook != null && !ScaffoldPlacement.isLiningUp()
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

}
