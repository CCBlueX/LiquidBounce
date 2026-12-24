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

import net.ccbluex.agent.simulation.SimulatedInput
import net.ccbluex.agent.simulation.SimulatedPlayer
import net.ccbluex.liquidbounce.utils.aiming.RotationManager
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.block.state
import net.ccbluex.liquidbounce.utils.block.targetfinding.BlockPlacementTarget
import net.ccbluex.liquidbounce.utils.block.targetfinding.PlacementPlan
import net.ccbluex.liquidbounce.utils.client.player
import net.ccbluex.liquidbounce.utils.client.world
import net.ccbluex.liquidbounce.utils.entity.fromClientPlayer
import net.ccbluex.liquidbounce.utils.inventory.HotbarItemSlot
import net.ccbluex.liquidbounce.utils.math.centerOnSide
import net.ccbluex.liquidbounce.utils.movement.DirectionalInput
import net.ccbluex.liquidbounce.utils.movement.getDirectionalInputForMovementYaw
import net.ccbluex.liquidbounce.utils.movement.inputFrameYaw
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.LadderBlock
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3

internal data class NoFallLadder(val pos: BlockPos, val facing: Direction) {
    @JvmField val support: BlockPos = pos.relative(facing.opposite)
    private val shape = Blocks.LADDER.defaultBlockState().setValue(LadderBlock.FACING, facing)
        .getCollisionShape(world, pos).bounds().move(pos)

    fun placement(slot: HotbarItemSlot): PlacementPlan =
        clickable(slot, pos, support, facing, AABB(support).centerOnSide(facing))

    /**
     * The support block is clicked on the top face of the block below it, at the point closest to the player. A
     * player falling at speed runs out of reach before the two-stage plan runs out of ticks, so the shortest way to
     * the face is what decides whether the plan fits at all.
     */
    fun supportPlacement(slot: HotbarItemSlot): PlacementPlan {
        val below = support.below()
        val center = Vec3.atCenterOf(below)
        val point = Vec3(
            player.x.coerceIn(center.x - 0.45, center.x + 0.45),
            center.y + 0.5,
            player.z.coerceIn(center.z - 0.45, center.z + 0.45),
        )
        return clickable(slot, support, below, Direction.UP, point)
    }

    private fun clickable(
        slot: HotbarItemSlot,
        placed: BlockPos,
        clicked: BlockPos,
        face: Direction,
        point: Vec3,
    ) = PlacementPlan(
        placed,
        BlockPlacementTarget(
            interactedBlockPos = clicked,
            placedBlock = placed,
            direction = face,
            interactionPoint = point,
            minPlacementY = clicked.y.toDouble(),
            rotation = Rotation.lookingAt(point = point, from = player.eyePosition),
        ),
        slot,
    )

    fun safeEntry(input: DirectionalInput, adjust: Boolean): Entry? =
        entries(pos, input, adjust).firstOrNull { clearance(it) > 0.0 }

    /**
     * How far into [pos] the player is at the tick it enters and how far it is clear of the ladder plate, negative
     * when the ladder would not be entered exactly then. The climb state is the one the tick ends in, so only the
     * position it ends at counts: a player still moving sideways is already a tick further than it was.
     */
    fun clearance(entry: Entry): Double {
        val halfWidth = player.bbWidth / 2.0
        fun margin(feet: Vec3): Double {
            val edge = minOf(feet.x - pos.x, pos.x + 1 - feet.x, feet.z - pos.z, pos.z + 1 - feet.z)
            val distance = when (facing) {
                Direction.EAST -> feet.x - shape.maxX
                Direction.WEST -> shape.minX - feet.x
                Direction.SOUTH -> feet.z - shape.maxZ
                Direction.NORTH -> shape.minZ - feet.z
                else -> error("Vertical ladder")
            }
            return minOf(edge, distance - halfWidth)
        }
        return margin(entry.after)
    }

    /**
     * @param track where the feet stand at the start of each tick up to the entry, so the tick a click is due on can
     * be looked at: element `k` is the position `k` ticks from now.
     */
    data class Entry(val after: Vec3, val input: DirectionalInput, val tick: Int, val track: List<Vec3>) {
        /** The block the feet are in at the end of the tick the player enters the level of [y]. */
        fun column(y: Int): BlockPos = BlockPos.containing(after.x, y.toDouble(), after.z)

        /** The eye [index] ticks from now, or null when that tick lies past the entry. */
        fun eyeAt(index: Int): Vec3? =
            track.getOrNull(index)?.add(0.0, player.eyePosition.y - player.y, 0.0)
    }

    companion object {
        fun at(pos: BlockPos): NoFallLadder? {
            val state = pos.state ?: return null
            if (state.block !== Blocks.LADDER) return null
            return NoFallLadder(pos, state.getValue(LadderBlock.FACING))
        }

        fun entries(pos: BlockPos, input: DirectionalInput, adjust: Boolean): Sequence<Entry> = sequence {
            simulate(pos, input, inputFrameYaw())?.let { yield(it) }
            if (!adjust) return@sequence
            for (forward in -1..1) {
                for (strafe in -1..1) {
                    val keys = getDirectionalInputForMovementYaw(forward, strafe, player.yRot)
                    if (keys == input) continue
                    val direction = DirectionalInput(forward.toFloat(), strafe.toFloat())
                    val entry = simulate(pos, direction, RotationManager.movementYaw) ?: continue
                    yield(entry.copy(input = keys))
                }
            }
        }

        private fun simulate(pos: BlockPos, input: DirectionalInput, yaw: Float): Entry? {
            val simulated = SimulatedPlayer.fromClientPlayer(SimulatedInput.fromClientPlayer(input, jump = false))
            simulated.yRot = yaw
            val track = arrayListOf(simulated.position())
            repeat(20) { tick ->
                simulated.tick()
                val after = simulated.position()
                track += after
                if (after.y < pos.y + 1) {
                    return Entry(after, input, tick, track)
                }
                if (simulated.onGround()) return null
            }
            return null
        }
    }
}
