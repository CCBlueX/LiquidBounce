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

import net.ccbluex.liquidbounce.test.MinecraftBootstrap
import net.minecraft.core.BlockPos
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.Vec3
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.TestInstance
import kotlin.test.Test
import kotlin.test.assertEquals

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class SurroundingsSamplerTest {

    private class Scene : BlockGetter {
        val blocks = hashMapOf<BlockPos, BlockState>()
        val players = mutableListOf<PlayerTick>()
        val items = mutableListOf<EntityTick>()
        val expected = linkedMapOf<Int, MutableMap<String, List<Float>>>()

        override fun getBlockState(pos: BlockPos) = blocks[pos] ?: Blocks.AIR.defaultBlockState()
        override fun getFluidState(pos: BlockPos) = getBlockState(pos).fluidState
        override fun getBlockEntity(pos: BlockPos): BlockEntity? = null
        override fun getHeight() = 384
        override fun getMinY() = -64
    }

    @BeforeAll
    fun setUp() {
        MinecraftBootstrap.ensureInitialized()
    }

    @Test
    fun `surroundings are what the network was trained with`() {
        val scene = scene()
        for ((id, maps) in scene.expected) {
            val target = scene.players.first { it.id == uuid(id) }
            val actual = SurroundingsSampler(scene, target).sample(scene.players, scene.items)

            assertCells("floor of $id", maps.getValue("floor"), actual.floor.toList(), 41, 41)
            assertCells("ceiling of $id", maps.getValue("ceiling"), actual.ceiling.toList(), 41, 41)
            assertCells("poi of $id", maps.getValue("poi"), actual.poi.map { it.toFloat() }, 41, 41)
            assertCells("flags of $id", maps.getValue("flags"), actual.flags.map { it.toFloat() }, 41, 41)
            assertCells("voxels of $id", maps.getValue("voxels"), actual.voxels.map { it.toFloat() }, 13, 9, 13)
        }
    }

    private fun assertCells(name: String, expected: List<Float>, actual: List<Float>, vararg size: Int) {
        assertEquals(expected.size, actual.size, name)
        val first = expected.indices.firstOrNull { expected[it] != actual[it] } ?: return
        val cell = size.foldRight(first to emptyList<Int>()) { length, (rest, cell) ->
            rest / length to listOf(rest % length) + cell
        }.second
        assertEquals(expected[first], actual[first], "$name at $cell")
    }

    private fun scene() = Scene().apply {
        for (line in fixture("surroundings")) {
            when (line[0]) {
                "fill" -> {
                    val (x, y, z) = line.subList(1, 4).map { it.toInt() }
                    val to = line.subList(4, 7).map { it.toInt() }
                    val state = blockState(line.drop(7).joinToString(" "))
                    BlockPos.betweenClosed(x, y, z, to[0], to[1], to[2]).forEach { blocks[it.immutable()] = state }
                }
                "player" -> players += playerTick(line[1].toInt(), line.pos(), isSneaking = line[5].toBoolean())
                "item" -> items += EntityTick(
                    id = line[1].toInt(),
                    type = EntityClass.entries[line[5].toInt()],
                    pos = line.pos(),
                    velocity = Vec3.ZERO,
                    yRot = 0.0f,
                    xRot = 0.0f,
                )
                "expect" -> expected[line[1].toInt()] = hashMapOf()
                else -> expected.values.last()[line[0]] = line.drop(1).flatMap { run ->
                    List(run.substringAfter('x', "1").toInt()) { run.substringBefore('x').toFloat() }
                }
            }
        }
    }

    private fun List<String>.pos() = Vec3(this[2].toDouble(), this[3].toDouble(), this[4].toDouble())
}
