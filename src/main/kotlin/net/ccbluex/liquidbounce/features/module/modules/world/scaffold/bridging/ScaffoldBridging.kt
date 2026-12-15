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

import net.ccbluex.liquidbounce.config.types.group.Mode
import net.ccbluex.liquidbounce.config.types.group.ModeValueGroup
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.ModuleScaffold
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.ModuleScaffold.bridging
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.aiming.utils.RotationUtil.angleDifference
import net.ccbluex.liquidbounce.utils.block.targetfinding.BlockPlacementTarget
import net.ccbluex.liquidbounce.utils.client.player
import net.ccbluex.liquidbounce.utils.entity.getMovementDirectionOfInput
import net.ccbluex.liquidbounce.utils.math.geometry.Line
import net.ccbluex.liquidbounce.utils.movement.DirectionalInput
import net.minecraft.core.BlockPos
import net.minecraft.core.Vec3i
import net.minecraft.world.phys.Vec3
import kotlin.math.abs
import kotlin.math.round

internal data class ScaffoldHeldAim(val target: BlockPlacementTarget, val rotation: Rotation)

sealed class ScaffoldBridging(name: String, aliases: List<String> = emptyList()) : Mode(name, aliases) {

    final override val parent: ModeValueGroup<*>
        get() = bridging

    open val shouldHoldLook: Boolean
        get() = false

    open val isFacingForward: Boolean
        get() = false

    open val canClickUnseen: Boolean
        get() = true

    open val tolerance: Float
        get() = if (isFacingForward) FORWARD_TOLERANCE else 0f

    open val isExpanding: Boolean
        get() = false

    open val throughWalls: Boolean
        get() = false

    open val aimsAtBlockBox: Boolean
        get() = false

    open val usesOptimalLine: Boolean
        get() = true

    open val canFindTarget: Boolean
        get() = true

    open val canPlaceInAir: Boolean
        get() = false

    open val allowsAfterPlace: Boolean
        get() = true

    open val isRehearsed: Boolean
        get() = false

    open val usesMidHeightFace: Boolean
        get() = false

    open val heldYaw: Float?
        get() = null

    open val waitingLook: Rotation?
        get() = null

    open val searchedOffsets: List<Vec3i>?
        get() = null

    open fun look(): Rotation? = null

    internal open fun heldAim(): ScaffoldHeldAim? = null

    open fun hold(target: BlockPlacementTarget?, rotation: Rotation?) = Unit

    open fun placementPos(aimAt: (Vec3, Float) -> Rotation?): Vec3? = null

    open fun candidatePositions(start: Vec3, line: Line?): List<Vec3> = listOf(start)

    open fun targetedPosition(blockPos: BlockPos, defaultTarget: BlockPos, isJumpingInPlace: Boolean): BlockPos =
        defaultTarget

    open fun canJumpAtEdge(input: DirectionalInput): Boolean? = null

    open fun rotationFor(target: BlockPlacementTarget): Rotation? = target.rotation

    open fun wantedLine(row: Line): Line = row

    open fun onReset() = Unit

    companion object {

        const val FORWARD_TOLERANCE = 3f

        private var step: Float? = null

        fun movement(): Float? {
            val input = ModuleScaffold.rawInput
            if (input != DirectionalInput.NONE) {
                val movement = player.getMovementDirectionOfInput(input)
                val held = step
                if (held == null || abs(angleDifference(movement, held)) > 45f / 2 + 10f) {
                    step = round(movement / 45f) * 45f
                }
            }
            return step
        }

        fun reset() {
            step = null
            bridging.modes.forEach(ScaffoldBridging::onReset)
        }

    }

}
