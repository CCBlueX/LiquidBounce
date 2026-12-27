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

import net.minecraft.world.entity.Avatar.DEFAULT_EYE_HEIGHT
import net.minecraft.world.phys.Vec3
import java.util.UUID

internal const val PLAYER_TICKS = 501
internal const val ENTITY_TICKS = 23
internal const val MAP_SIZE = 41

internal data class PlayerTick(
    val id: UUID,
    val pos: Vec3,
    val yRot: Float,
    val xRot: Float,
    val swing: Float,
    val hurt: Float,
    val armor: Float,
    val flags: Int,
    val mainHand: HeldItemClass,
    val offHand: HeldItemClass,
) {
    val eyeHeight get() = if (PlayerFlag.SNEAKING in this) 1.27 else DEFAULT_EYE_HEIGHT.toDouble()
    val eyePos: Vec3 get() = pos.add(0.0, eyeHeight, 0.0)

    operator fun contains(flag: PlayerFlag) = flags and flag.bit != 0
}

internal class EntityTick(
    val id: Int,
    val type: EntityClass,
    val pos: Vec3,
    val velocity: Vec3,
    val yRot: Float,
    val xRot: Float,
)

internal class SceneTick(val players: List<PlayerTick>, val entities: List<EntityTick>)

internal class PlayerSurroundings(
    val floor: FloatArray,
    val ceiling: FloatArray,
    val poi: ByteArray,
    val flags: ByteArray,
    val voxels: ByteArray,
)

internal class ShotState(
    val shooter: Vec3,
    val secondsSinceArrow: Double,
    val arrows: Int,
    val drawLeft: Double,
    val tick: Int,
    val delay: Double,
)

internal class MotionScene(
    val target: UUID,
    val ticks: List<SceneTick>,
    val surroundings: PlayerSurroundings,
    val gameMode: Int,
    val shot: ShotState,
    val memory: DoubleArray?,
)
