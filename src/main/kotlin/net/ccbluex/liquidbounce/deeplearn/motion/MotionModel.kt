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

import ai.djl.Model
import ai.djl.ndarray.NDList
import ai.djl.ndarray.types.DataType
import ai.djl.ndarray.types.Shape
import ai.djl.translate.NoBatchifyTranslator
import ai.djl.translate.TranslatorContext
import net.minecraft.world.phys.Vec3
import java.io.InputStream
import java.nio.Buffer
import java.nio.ByteBuffer
import java.nio.DoubleBuffer
import java.nio.FloatBuffer
import java.nio.IntBuffer
import java.nio.LongBuffer
import java.util.UUID

internal class MotionModel(file: InputStream) {

    private val predictor = Model.newInstance("motion").apply { load(file) }.newPredictor(MotionTranslator)

    fun predict(scene: MotionScene): PredictedMotion = predictor.predict(scene)
}

private object MotionTranslator : NoBatchifyTranslator<MotionScene, PredictedMotion> {

    override fun processInput(ctx: TranslatorContext, input: MotionScene) =
        NDList(input.toInputs().map { ctx.ndManager.create(it.data, it.shape, it.type) })

    override fun processOutput(ctx: TranslatorContext, list: NDList): PredictedMotion {
        val mixture = if (list.size > 3) {
            val tensor = list[3]
            MotionMixture(tensor.shape.get(0).toInt(), tensor.toFloatArray())
        } else {
            null
        }
        return PredictedMotion(
            list[0].toFloatArray(),
            list[1].toFloatArray().first() > 0.5f,
            list[2].toDoubleArray(),
            mixture,
        )
    }
}

internal class MotionInput(val data: Buffer, val type: DataType, vararg size: Int) {
    val shape = Shape(size.map { it.toLong() })
}

internal fun MotionScene.toInputs(): List<MotionInput> =
    ticks.playerInputs(target) + ticks.takeLast(ENTITY_TICKS).entityInputs() + surroundings.toInputs() + listOf(
        MotionInput(LongBuffer.wrap(longArrayOf(gameMode.toLong())), DataType.INT64, 1),
        MotionInput(DoubleBuffer.wrap(memory ?: DoubleArray(0)), DataType.FLOAT64, 8, (memory?.size ?: 0) / 8),
        shot.toInput(),
    )

private fun List<SceneTick>.playerInputs(target: UUID): List<MotionInput> {
    val rows = hashMapOf(target to 0)
    forEach { tick -> tick.players.forEach { rows.putIfAbsent(it.id, rows.size) } }

    val cells = rows.size * PLAYER_TICKS
    val pos = DoubleArray(cells * 3)
    val look = FloatArray(cells * 2)
    val values = FloatArray(cells * 3)
    val flags = IntArray(cells)
    val items = ByteArray(cells * 2)
    val present = ByteArray(cells)

    forEachIndexed { tick, scene ->
        for (player in scene.players) {
            val cell = (rows.getValue(player.id) + 1) * PLAYER_TICKS - size + tick
            pos.put(cell, player.pos)
            look.put(cell, player.yRot, player.xRot)
            values.put(cell, player.swing, player.hurt, player.armor)
            flags[cell] = player.flags
            items[cell * 2] = player.mainHand.ordinal.toByte()
            items[cell * 2 + 1] = player.offHand.ordinal.toByte()
            present[cell] = 1
        }
    }

    val players = rows.size
    return listOf(
        MotionInput(DoubleBuffer.wrap(pos), DataType.FLOAT64, players, PLAYER_TICKS, 3),
        MotionInput(FloatBuffer.wrap(look), DataType.FLOAT32, players, PLAYER_TICKS, 2),
        MotionInput(FloatBuffer.wrap(values), DataType.FLOAT32, players, PLAYER_TICKS, 3),
        MotionInput(IntBuffer.wrap(flags), DataType.INT32, players, PLAYER_TICKS),
        MotionInput(ByteBuffer.wrap(items), DataType.UINT8, players, PLAYER_TICKS, 2),
        MotionInput(ByteBuffer.wrap(present), DataType.BOOLEAN, players, PLAYER_TICKS),
    )
}

private fun List<SceneTick>.entityInputs(): List<MotionInput> {
    val rows = hashMapOf<Int, Int>()
    forEach { tick -> tick.entities.forEach { rows.putIfAbsent(it.id, rows.size) } }

    val cells = rows.size * ENTITY_TICKS
    val pos = DoubleArray(cells * 3)
    val velocity = FloatArray(cells * 3)
    val look = FloatArray(cells * 2)
    val types = LongArray(rows.size)
    val present = ByteArray(cells)

    forEachIndexed { tick, scene ->
        for (entity in scene.entities) {
            val row = rows.getValue(entity.id)
            val cell = (row + 1) * ENTITY_TICKS - size + tick
            pos.put(cell, entity.pos)
            velocity.put(
                cell,
                entity.velocity.x.toFloat(),
                entity.velocity.y.toFloat(),
                entity.velocity.z.toFloat(),
            )
            look.put(cell, entity.yRot, entity.xRot)
            types[row] = entity.type.ordinal.toLong()
            present[cell] = 1
        }
    }

    val entities = rows.size
    return listOf(
        MotionInput(DoubleBuffer.wrap(pos), DataType.FLOAT64, entities, ENTITY_TICKS, 3),
        MotionInput(FloatBuffer.wrap(velocity), DataType.FLOAT32, entities, ENTITY_TICKS, 3),
        MotionInput(FloatBuffer.wrap(look), DataType.FLOAT32, entities, ENTITY_TICKS, 2),
        MotionInput(LongBuffer.wrap(types), DataType.INT64, entities),
        MotionInput(ByteBuffer.wrap(present), DataType.BOOLEAN, entities, ENTITY_TICKS),
    )
}

private fun PlayerSurroundings.toInputs() = listOf(
    MotionInput(FloatBuffer.wrap(floor), DataType.FLOAT32, MAP_SIZE, MAP_SIZE),
    MotionInput(FloatBuffer.wrap(ceiling), DataType.FLOAT32, MAP_SIZE, MAP_SIZE),
    MotionInput(ByteBuffer.wrap(poi), DataType.UINT8, MAP_SIZE, MAP_SIZE),
    MotionInput(ByteBuffer.wrap(flags), DataType.UINT8, MAP_SIZE, MAP_SIZE),
    MotionInput(ByteBuffer.wrap(voxels), DataType.UINT8, 13, 9, 13),
)

private fun ShotState.toInput() = MotionInput(
    DoubleBuffer.wrap(
        doubleArrayOf(
            shooter.x, shooter.y, shooter.z, secondsSinceArrow, arrows.toDouble(), drawLeft, tick.toDouble(), delay,
        ),
    ),
    DataType.FLOAT64,
    8,
)

private fun DoubleArray.put(cell: Int, pos: Vec3) {
    this[cell * 3] = pos.x
    this[cell * 3 + 1] = pos.y
    this[cell * 3 + 2] = pos.z
}

private fun FloatArray.put(cell: Int, vararg values: Float) = values.copyInto(this, cell * values.size)
