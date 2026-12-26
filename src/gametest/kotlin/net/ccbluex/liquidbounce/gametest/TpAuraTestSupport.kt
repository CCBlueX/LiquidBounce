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
import net.ccbluex.gametest.harness.action.query
import net.ccbluex.gametest.harness.action.summon
import net.ccbluex.liquidbounce.config.types.group.ValueGroup
import net.ccbluex.liquidbounce.features.module.modules.combat.tpaura.ModuleTpAura
import net.ccbluex.liquidbounce.gametest.harness.setting
import net.minecraft.core.BlockPos
import net.minecraft.world.phys.Vec3

internal const val TPAURA_FULL_HEALTH = 20f
internal const val TPAURA_WITCH_HEALTH = 26f
internal const val TPAURA_RETURN_DISTANCE = 2.5
internal const val TPAURA_VANILLA_REACH = 6.0
internal const val TPAURA_HUSK = "{NoAI:1b,Silent:1b,PersistenceRequired:1b}"
internal const val TPAURA_HUSK_AIR = "{NoAI:1b,Silent:1b,PersistenceRequired:1b,NoGravity:1b}"
internal const val TPAURA_WITCH = "{NoAI:1b,Silent:1b,PersistenceRequired:1b}"
private val TPAURA_HEALTH_FORMAT = Regex("""(-?[\d.]+)f$""")

internal fun tpAuraTarget(): ValueGroup = ModuleTpAura.setting<Any>("Target") as ValueGroup

internal fun tpAuraSteps(): ValueGroup = ModuleTpAura.setting<Any>("Steps") as ValueGroup

internal fun tpAuraThroughWall(): ValueGroup = ModuleTpAura.setting<Any>("ThroughWall") as ValueGroup

internal fun tpAuraPrediction(): ValueGroup = ModuleTpAura.setting<Any>("Prediction") as ValueGroup

internal fun tpAuraManual(): ValueGroup = ModuleTpAura.setting<Any>("AttackManually") as ValueGroup

internal fun GameTestScope.buildArena() {
    val y = origin.y
    fill(BlockPos(-12, y - 1, -12), BlockPos(12, y - 1, 48), "minecraft:stone")
    fill(BlockPos(-12, y, -12), BlockPos(12, y + 12, 48), "minecraft:air")
}

internal fun GameTestScope.resetPlayer() {
    run("tp $playerName 0.5 ${origin.y} 0.5 0 0")
    ticks(5)
}

internal fun GameTestScope.clearMobs() {
    run("kill @e[type=minecraft:husk]")
    run("kill @e[type=minecraft:witch]")
    ticks(5)
}

internal fun GameTestScope.summonHusk(pos: BlockPos, nbt: String = TPAURA_HUSK) {
    summon("minecraft:husk", pos, nbt)
}

internal fun GameTestScope.entityHealth(type: String): Float =
    query("data get entity @e[type=$type,limit=1] Health", TPAURA_HEALTH_FORMAT).groupValues[1].toFloat()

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
