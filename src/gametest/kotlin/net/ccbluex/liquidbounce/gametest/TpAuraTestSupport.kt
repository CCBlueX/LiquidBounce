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

internal const val TARGET_DISTANCE = 12
internal const val NEAR_DISTANCE = 4
internal const val FAR_DISTANCE = 40
internal const val AIR_HEIGHT = 10
internal const val WAIT_TICKS = 300
internal const val FAR_TIMEOUT = 600
internal const val WALL_WAIT_TICKS = 60
internal const val THROUGH_WALL_RANGE = 3f
internal const val TPAURA_FULL_HEALTH = 20f
internal const val TPAURA_WITCH_HEALTH = 26f
internal const val TPAURA_RETURN_DISTANCE = 2.5
internal const val TPAURA_VANILLA_REACH = 6.0
internal const val TPAURA_HUSK = "{NoAI:1b,Silent:1b,PersistenceRequired:1b}"
internal const val TPAURA_HUSK_AIR = "{NoAI:1b,Silent:1b,PersistenceRequired:1b,NoGravity:1b}"
internal const val TPAURA_WITCH = "{NoAI:1b,Silent:1b,PersistenceRequired:1b}"
internal val TPAURA_HEALTH_FORMAT = Regex("""(-?[\d.]+)f$""")

internal fun tpAuraTarget(): ValueGroup = ModuleTpAura.setting<Any>("Target") as ValueGroup

internal fun tpAuraSteps(): ValueGroup = ModuleTpAura.setting<Any>("Steps") as ValueGroup

internal fun tpAuraThroughWall(): ValueGroup = ModuleTpAura.setting<Any>("ThroughWall") as ValueGroup

internal fun tpAuraPrediction(): ValueGroup = ModuleTpAura.setting<Any>("Prediction") as ValueGroup

internal fun tpAuraSpray(): ValueGroup = tpAuraPrediction().setting<Any>("Spray") as ValueGroup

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
