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

package net.ccbluex.liquidbounce.features.module.modules.combat.aimbot.autobow

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.entity.Entity
import net.minecraft.world.level.CollisionGetter
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import kotlin.math.abs
import kotlin.math.floor

internal class AutoBowTerrainQuery(
    private val level: CollisionGetter,
    private val entity: Entity?,
) {
    private val mutablePos = BlockPos.MutableBlockPos()

    fun collides(x: Double, y: Double, z: Double): Boolean {
        val box = AABB(
            x - PLAYER_HALF_WIDTH,
            y + 0.01,
            z - PLAYER_HALF_WIDTH,
            x + PLAYER_HALF_WIDTH,
            y + 1.78,
            z + PLAYER_HALF_WIDTH,
        )
        return !level.noBlockCollision(entity, box)
    }

    fun isGrounded(x: Double, y: Double, z: Double): Boolean {
        val box = AABB(
            x - 0.305,
            y - 0.05,
            z - 0.305,
            x + 0.305,
            y + 0.01,
            z + 0.305,
        )
        return !level.noBlockCollision(entity, box)
    }

    fun openness5x5(x: Double, y: Double, z: Double): Int {
        val cx = floor(x).toInt()
        val cz = floor(z).toInt()
        val hiY = floor(y + 1.5).toInt()
        val loY = floor(y - 2.5).toInt()
        var count = 0
        for (dx in -2..2) {
            for (dz in -2..2) {
                if (dx == 0 && dz == 0) {
                    continue
                }
                val top = columnTop(bx = cx + dx, bz = cz + dz, hiY = hiY, loY = loY, ceilingY = y + 1.5)
                if (top.isFinite() && isHeadClear(cx + dx, floor(top + 1.2).toInt(), cz + dz)) {
                    count++
                }
            }
        }
        return count
    }

    fun floorBelow(
        x: Double,
        y: Double,
        z: Double,
        maxDrop: Double,
        maxRise: Double,
    ): Double? {
        val minX = floor(x - PLAYER_HALF_WIDTH).toInt()
        val maxX = floor(x + PLAYER_HALF_WIDTH).toInt()
        val minZ = floor(z - PLAYER_HALF_WIDTH).toInt()
        val maxZ = floor(z + PLAYER_HALF_WIDTH).toInt()
        val hiY = floor(y + maxRise).toInt()
        val loY = floor(y - maxDrop).toInt()
        var best = Double.NEGATIVE_INFINITY

        for (bx in minX..maxX) {
            for (bz in minZ..maxZ) {
                val colTop = columnTop(bx = bx, bz = bz, hiY = hiY, loY = loY, ceilingY = y + maxRise)
                if (colTop > best) {
                    best = colTop
                }
            }
        }
        return if (best.isFinite()) best else null
    }

    fun nearestFloorAround(
        x: Double,
        y: Double,
        z: Double,
        maxDrop: Double,
        maxRise: Double,
    ): Vec3? {
        val offsets = arrayOf(
            doubleArrayOf(0.55, 0.0),
            doubleArrayOf(-0.55, 0.0),
            doubleArrayOf(0.0, 0.55),
            doubleArrayOf(0.0, -0.55),
            doubleArrayOf(0.55, 0.55),
            doubleArrayOf(0.55, -0.55),
            doubleArrayOf(-0.55, 0.55),
            doubleArrayOf(-0.55, -0.55),
        )
        var bestFloor = Double.NEGATIVE_INFINITY
        var bestX = x
        var bestZ = z
        var bestDistSqr = Double.POSITIVE_INFINITY
        for (off in offsets) {
            val nx = x + off[0]
            val nz = z + off[1]
            val fl = floorBelow(x = nx, y = y, z = nz, maxDrop = maxDrop, maxRise = maxRise) ?: continue
            if (collides(nx, fl, nz)) {
                continue
            }
            val d2 = off[0] * off[0] + off[1] * off[1]
            if (fl > bestFloor + 0.1 || (abs(fl - bestFloor) <= 0.1 && d2 < bestDistSqr)) {
                bestFloor = fl
                bestX = nx
                bestZ = nz
                bestDistSqr = d2
            }
        }
        if (!bestFloor.isFinite()) {
            return null
        }
        return Vec3(x + 0.25 * (bestX - x), bestFloor, z + 0.25 * (bestZ - z))
    }

    private fun isHeadClear(bx: Int, by: Int, bz: Int): Boolean {
        mutablePos.set(bx, by, bz)
        return level.getBlockState(mutablePos).getCollisionShape(level, mutablePos).isEmpty
    }

    private fun columnTop(bx: Int, bz: Int, hiY: Int, loY: Int, ceilingY: Double): Double {
        for (by in hiY downTo loY) {
            mutablePos.set(bx, by, bz)
            val shape = level.getBlockState(mutablePos).getCollisionShape(level, mutablePos)
            if (!shape.isEmpty) {
                val top = by + shape.max(Direction.Axis.Y)
                if (top <= ceilingY) {
                    return top
                }
            }
        }
        return Double.NEGATIVE_INFINITY
    }
}
