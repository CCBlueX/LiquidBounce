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

package net.ccbluex.liquidbounce.deeplearn.motion

import net.ccbluex.liquidbounce.utils.math.floorToInt
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.EmptyBlockGetter
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.material.Fluids
import java.util.IdentityHashMap
import kotlin.math.roundToInt

private class BlockForm(state: BlockState) {
    private val shape = state.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO)

    val type = BlockClass.of(state)
    val hasCollision = !shape.isEmpty
    val bottom = shape.min(Direction.Axis.Y).toFloat()
    val top = shape.max(Direction.Axis.Y).toFloat()
    val isWater = state.fluidState.type.isSame(Fluids.WATER)
    val isLava = state.fluidState.type.isSame(Fluids.LAVA)
    val isObstacle = hasCollision && type != BlockClass.DOOR && type != BlockClass.CLIMBABLE
}

internal class SurroundingsSampler(private val level: BlockGetter, private val target: PlayerTick) {

    private val forms = IdentityHashMap<BlockState, BlockForm>()
    private val pos = BlockPos.MutableBlockPos()
    private val center = BlockPos.containing(target.pos)
    private val feet = target.pos.y

    fun sample(players: List<PlayerTick>, items: List<EntityTick>): PlayerSurroundings {
        val floor = FloatArray(MAP_SIZE * MAP_SIZE)
        val ceiling = FloatArray(MAP_SIZE * MAP_SIZE)
        val poi = ByteArray(MAP_SIZE * MAP_SIZE)
        val flags = ByteArray(MAP_SIZE * MAP_SIZE)

        for (index in poi.indices) {
            val x = center.x + index % MAP_SIZE - MAP_SIZE / 2
            val z = center.z + index / MAP_SIZE - MAP_SIZE / 2
            val surface = surfaceAt(x, z)
            val height = (surface - feet).coerceIn(-10.0, 14.0)

            floor[index] = height.rounded()
            ceiling[index] = when {
                surface.isFinite() -> ceilingAt(x, z, feet + height + target.eyeHeight).rounded()
                surface > 0.0 -> 0.0f
                else -> 4.0f
            }
            flags[index] = if (formAt(x, (feet + target.eyeHeight).floorToInt(), z).hasCollision) 4 else 0
            samplePoi(x, if (surface.isFinite()) (feet + height).floorToInt() else center.y, z, index, poi, flags)
        }

        items.forEach { poi.raise(columnOf(BlockPos.containing(it.pos)), it.type.block) }
        players.forEach { player ->
            val column = columnOf(BlockPos.containing(player.pos))
            if (column != poi.size / 2) {
                poi.raise(column, BlockClass.PLAYER)
            }
        }

        return PlayerSurroundings(floor, ceiling, poi, flags, voxels(items))
    }

    private fun samplePoi(x: Int, y: Int, z: Int, index: Int, poi: ByteArray, flags: ByteArray) {
        for (height in y - 2..y + 2) {
            val form = formAt(x, height, z)
            if (form.type >= BlockClass.STAIRS) {
                poi.raise(index, form.type)
            }
            if (form.isWater) {
                flags[index] = (flags[index].toInt() or 1).toByte()
            }
            if (form.isLava) {
                flags[index] = (flags[index].toInt() or 2).toByte()
            }
        }
    }

    private fun voxels(items: List<EntityTick>): ByteArray {
        val voxels = ByteArray(13 * 9 * 13) { index ->
            val form = formAt(center.x + index % 13 - 6, center.y + index / 13 % 9 - 4, center.z + index / 117 - 6)
            form.type.ordinal.toByte()
        }
        for (item in items) {
            val offset = BlockPos.containing(item.pos).subtract(center).offset(6, 4, 6)
            if (offset.x !in 0..<13 || offset.y !in 0..<9 || offset.z !in 0..<13) {
                continue
            }
            val index = (offset.z * 9 + offset.y) * 13 + offset.x
            if (voxels[index] == BlockClass.AIR.ordinal.toByte() || voxels[index] >= BlockClass.ITEM.ordinal) {
                voxels.raise(index, item.type.block)
            }
        }
        return voxels
    }

    private fun surfaceAt(x: Int, z: Int): Double {
        val start = (feet + 1.5).floorToInt()
        val below = firstSurface(x, z, start downTo (feet - 10.0).floorToInt(), feet + 1.501)
        if (below.isFinite()) {
            return below
        }
        val above = firstSurface(x, z, start..(feet + 14.0).floorToInt(), feet + 14.001)
        return if (above.isFinite()) above else maxOf(below, above)
    }

    private fun firstSurface(x: Int, z: Int, heights: IntProgression, highest: Double): Double {
        var missing = Double.NEGATIVE_INFINITY
        for (y in heights) {
            val form = formAt(x, y, z)
            if (form.hasCollision) {
                val top = (y + form.top).toDouble()
                if (top <= highest && hasHeadroom(x, z, top)) {
                    return top
                }
                missing = Double.POSITIVE_INFINITY
            }
        }
        return missing
    }

    private fun hasHeadroom(x: Int, z: Int, surface: Double) =
        ((surface + 0.02).floorToInt()..(surface + 1.45).floorToInt()).none { y ->
            val form = formAt(x, y, z)
            form.isObstacle && y + form.top > surface + 0.02 && y + form.bottom < surface + 1.45
        }

    private fun ceilingAt(x: Int, z: Int, eyes: Double): Double {
        for (y in eyes.floorToInt()..(eyes + 4.0).floorToInt()) {
            val form = formAt(x, y, z)
            if (form.hasCollision && y + form.top > eyes) {
                return (y + form.bottom - eyes).coerceIn(0.0, 4.0)
            }
        }
        return 4.0
    }

    private fun formAt(x: Int, y: Int, z: Int): BlockForm {
        val state = level.getBlockState(pos.set(x, y, z))
        return forms.getOrPut(state) { BlockForm(state) }
    }

    private fun columnOf(pos: BlockPos): Int {
        val x = pos.x - center.x + MAP_SIZE / 2
        val z = pos.z - center.z + MAP_SIZE / 2
        return if (x in 0..<MAP_SIZE && z in 0..<MAP_SIZE) z * MAP_SIZE + x else -1
    }
}

private val EntityClass.block get() = if (this == EntityClass.RESOURCE) BlockClass.RESOURCE else BlockClass.ITEM

private fun Double.rounded() = (this * 256.0).roundToInt() / 256.0f

private fun ByteArray.raise(index: Int, type: BlockClass) {
    if (index in indices && this[index] < type.ordinal) {
        this[index] = type.ordinal.toByte()
    }
}
