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
package net.ccbluex.liquidbounce.gametest

import net.ccbluex.gametest.harness.GameTestScope
import net.ccbluex.gametest.harness.action.fill
import net.minecraft.world.phys.Vec3

internal fun GameTestScope.huskHealth(): Float = entityHealth("minecraft:husk")

internal fun GameTestScope.witchHealth(): Float = entityHealth("minecraft:witch")

internal fun GameTestScope.awaitHurtTracking(start: Vec3, timeout: Int): Double {
    var farthest = 0.0
    awaitCondition("the husk to be hurt", timeout) {
        val distance = serverPosition().distanceTo(start)
        if (distance > farthest) {
            farthest = distance
        }
        huskHealth() < TPAURA_FULL_HEALTH
    }
    return farthest
}

internal fun GameTestScope.awaitReturn(start: Vec3, timeout: Int) {
    awaitCondition("the player to return", timeout) {
        serverPosition().distanceTo(start) <= TPAURA_RETURN_DISTANCE
    }
}

internal fun GameTestScope.applyResistance() {
    run("effect give @e[type=minecraft:husk] resistance infinite 3")
    ticks(2)
}

internal fun GameTestScope.fillRoom(block: String) {
    fill(origin.offset(-1, 0, -1), origin.offset(1, 2, -1), block)
    fill(origin.offset(-1, 0, 1), origin.offset(1, 2, 1), block)
    fill(origin.offset(-1, 0, -1), origin.offset(-1, 2, 1), block)
    fill(origin.offset(1, 0, -1), origin.offset(1, 2, 1), block)
    fill(origin.offset(-1, 3, -1), origin.offset(1, 3, 1), block)
}

internal fun GameTestScope.fillEnclosedBox(block: String) {
    fill(origin.offset(1, 0, -2), origin.offset(5, 3, 2), block)
    fill(origin.offset(3, 0, 0), origin.offset(3, 1, 0), "minecraft:air")
}

internal fun GameTestScope.fillFallbackWall(block: String) {
    fill(origin.offset(-5, 0, 2), origin.offset(5, 2, 8), block)
}

internal fun GameTestScope.fillWallSegment(block: String) {
    fill(origin.offset(-2, 0, 6), origin.offset(2, 3, 6), block)
}

internal fun GameTestScope.fillTargetShell(block: String) {
    fill(origin.offset(-8, 0, 5), origin.offset(8, 6, 5), block)
    fill(origin.offset(-8, 0, 20), origin.offset(8, 6, 20), block)
    fill(origin.offset(-8, 0, 5), origin.offset(-8, 6, 20), block)
    fill(origin.offset(8, 0, 5), origin.offset(8, 6, 20), block)
    fill(origin.offset(-8, 6, 5), origin.offset(8, 6, 20), block)
}
