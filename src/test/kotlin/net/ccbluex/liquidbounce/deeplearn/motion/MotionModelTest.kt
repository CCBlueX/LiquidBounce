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

import ai.djl.ndarray.types.DataType
import ai.djl.ndarray.types.Shape
import net.ccbluex.liquidbounce.features.module.modules.combat.aimbot.autobow.AutoBowAiPrediction.GameMode
import net.minecraft.world.phys.Vec3
import java.nio.ByteBuffer
import java.nio.DoubleBuffer
import java.nio.FloatBuffer
import java.nio.IntBuffer
import java.nio.LongBuffer
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

class MotionModelTest {

    private val surroundings = PlayerSurroundings(
        floor = FloatArray(1681) { it.toFloat() },
        ceiling = FloatArray(1681) { -it.toFloat() },
        poi = ByteArray(1681) { (it % 25).toByte() },
        flags = ByteArray(1681) { (it % 8).toByte() },
        voxels = ByteArray(1521) { (it % 23).toByte() },
    )

    private fun scene(vararg ticks: SceneTick, memory: DoubleArray? = null) = MotionScene(
        target = uuid(7),
        ticks = ticks.asList(),
        surroundings = surroundings,
        gameMode = 3,
        shot = ShotState(
            shooter = Vec3(1.0, 2.0, 3.0),
            secondsSinceArrow = 0.5,
            arrows = 4,
            drawLeft = 0.25,
            tick = 900,
            delay = 3.5,
        ),
        memory = memory,
    )

    private fun player(id: Int, x: Double) = PlayerTick(
        id = uuid(id),
        pos = Vec3(x, 64.0, -x),
        yRot = 90f,
        xRot = -10f,
        swing = 0.5f,
        hurt = 0.1f,
        armor = 0.8f,
        flags = 1025,
        mainHand = HeldItemClass.BOW,
        offHand = HeldItemClass.SHIELD,
    )

    private fun entity(id: Int, x: Double) = EntityTick(
        id = id,
        type = EntityClass.ARROW,
        pos = Vec3(x, 65.0, -x),
        velocity = Vec3(20.0, -1.0, 4.0),
        yRot = 45f,
        xRot = 5f,
    )

    private fun MotionInput.doubles(from: Int, count: Int) = List(count) { (data as DoubleBuffer).get(from + it) }

    private fun MotionInput.floats(from: Int, count: Int) = List(count) { (data as FloatBuffer).get(from + it) }

    private fun MotionInput.bytes() = (data as ByteBuffer).array()

    private fun MotionInput.setCells() = bytes().indices.filter { bytes()[it] == 1.toByte() }

    @Test
    fun `inputs have the order, types and shapes of the file`() {
        val inputs = scene(
            SceneTick(listOf(player(3, 1.0), player(7, 2.0), player(9, 3.0)), listOf(entity(50, 1.0), entity(51, 2.0))),
        ).toInputs()

        val expected = listOf(
            DataType.FLOAT64 to Shape(3, 501, 3),
            DataType.FLOAT32 to Shape(3, 501, 2),
            DataType.FLOAT32 to Shape(3, 501, 3),
            DataType.INT32 to Shape(3, 501),
            DataType.UINT8 to Shape(3, 501, 2),
            DataType.BOOLEAN to Shape(3, 501),
            DataType.FLOAT64 to Shape(2, 23, 3),
            DataType.FLOAT32 to Shape(2, 23, 3),
            DataType.FLOAT32 to Shape(2, 23, 2),
            DataType.INT64 to Shape(2),
            DataType.BOOLEAN to Shape(2, 23),
            DataType.FLOAT32 to Shape(41, 41),
            DataType.FLOAT32 to Shape(41, 41),
            DataType.UINT8 to Shape(41, 41),
            DataType.UINT8 to Shape(41, 41),
            DataType.UINT8 to Shape(13, 9, 13),
            DataType.INT64 to Shape(1),
            DataType.FLOAT64 to Shape(8, 0),
            DataType.FLOAT64 to Shape(8),
        )
        assertEquals(expected, inputs.map { it.type to it.shape })
        assertEquals(expected.map { (_, shape) -> shape.size() }, inputs.map { it.data.capacity().toLong() })
    }

    @Test
    fun `target is row zero and short history ends now`() {
        val inputs = scene(
            SceneTick(listOf(player(3, 10.0), player(7, 20.0)), emptyList()),
            SceneTick(listOf(player(7, 21.0)), emptyList()),
            SceneTick(listOf(player(7, 22.0), player(3, 12.0)), emptyList()),
        ).toInputs()
        val other = 501 + 498

        assertEquals(listOf(498, 499, 500, other, other + 2), inputs[5].setCells())
        assertEquals(listOf(20.0, 64.0, -20.0, 21.0, 64.0, -21.0, 22.0, 64.0, -22.0), inputs[0].doubles(498 * 3, 9))
        assertEquals(listOf(10.0, 64.0, -10.0, 0.0, 0.0, 0.0, 12.0, 64.0, -12.0), inputs[0].doubles(other * 3, 9))
        assertEquals(listOf(0f, 0f, 90f, -10f), inputs[1].floats((other + 1) * 2, 4))
        assertEquals(listOf(0f, 0f, 0f, 0.5f, 0.1f, 0.8f), inputs[2].floats((other + 1) * 3, 6))
        assertEquals(listOf(0, 1025), List(2) { (inputs[3].data as IntBuffer).get(other + 1 + it) })
        assertEquals(listOf<Byte>(0, 0, 1, 4), inputs[4].bytes().drop((other + 1) * 2).take(4))
    }

    @Test
    fun `target keeps row zero while it is absent`() {
        val inputs = scene(SceneTick(listOf(player(3, 10.0)), emptyList())).toInputs()

        assertEquals(Shape(2, 501), inputs[5].shape)
        assertEquals(listOf(501 + 500), inputs[5].setCells())
    }

    @Test
    fun `entities use the last 23 ticks`() {
        val ticks = Array(30) { tick ->
            SceneTick(
                listOf(player(7, 1.0)),
                listOfNotNull(entity(40, 1.0).takeIf { tick < 7 }, entity(50, tick.toDouble()).takeIf { tick >= 28 }),
            )
        }
        val inputs = scene(*ticks).toInputs()

        assertEquals(Shape(1, 23, 3), inputs[6].shape)
        assertEquals(listOf(21, 22), inputs[10].setCells())
        assertEquals(listOf(0.0, 0.0, 0.0, 28.0, 65.0, -28.0, 29.0, 65.0, -29.0), inputs[6].doubles(20 * 3, 9))
        assertEquals(listOf(20f, -1f, 4f), inputs[7].floats(22 * 3, 3))
        assertEquals(listOf(45f, 5f), inputs[8].floats(22 * 2, 2))
        assertContentEquals(longArrayOf(2), (inputs[9].data as LongBuffer).array())
    }

    @Test
    fun `scene without entities has empty entity inputs`() {
        val inputs = scene(SceneTick(listOf(player(7, 1.0)), emptyList())).toInputs()

        assertEquals(
            listOf(Shape(0, 23, 3), Shape(0, 23, 3), Shape(0, 23, 2), Shape(0), Shape(0, 23)),
            inputs.subList(6, 11).map { it.shape },
        )
    }

    @Test
    fun `surroundings, game mode, memory and shot are passed as they are`() {
        val memory = DoubleArray(24) { it / 2.0 }
        val inputs = scene(SceneTick(listOf(player(7, 1.0)), emptyList()), memory = memory).toInputs()

        assertContentEquals(surroundings.floor, (inputs[11].data as FloatBuffer).array())
        assertContentEquals(surroundings.ceiling, (inputs[12].data as FloatBuffer).array())
        assertContentEquals(surroundings.poi, inputs[13].bytes())
        assertContentEquals(surroundings.flags, inputs[14].bytes())
        assertContentEquals(surroundings.voxels, inputs[15].bytes())
        assertContentEquals(longArrayOf(3), (inputs[16].data as LongBuffer).array())
        assertEquals(Shape(8, 3), inputs[17].shape)
        assertContentEquals(memory, (inputs[17].data as DoubleBuffer).array())
        assertEquals(listOf(1.0, 2.0, 3.0, 0.5, 4.0, 0.25, 900.0, 3.5), inputs[18].doubles(0, 8))
    }

    @Test
    fun `flags, entities and game modes keep the numbers the network was trained with`() {
        assertEquals(
            "ON_GROUND SNEAKING SPRINTING USING_ITEM SWINGING HURT PLACING_BLOCK LOCAL SPEED SLOWNESS JUMP_BOOST",
            PlayerFlag.entries.joinToString(" "),
        )
        assertEquals(
            "NONE PLAYER ARROW ENDER_PEARL POTION THROWABLE RESOURCE ITEM",
            EntityClass.entries.joinToString(" "),
        )
        assertEquals("PVP SKY_WARS MURDER_MYSTERY BED_WARS", GameMode.entries.joinToString(" "))
    }
}
