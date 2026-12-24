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
import net.ccbluex.gametest.harness.SingleplayerGameTest
import net.ccbluex.gametest.harness.action.awaitServer
import net.ccbluex.gametest.harness.action.fill
import net.ccbluex.gametest.harness.action.query
import net.ccbluex.gametest.harness.action.summon
import net.ccbluex.liquidbounce.config.types.group.ValueGroup
import net.ccbluex.liquidbounce.features.module.modules.combat.tpaura.ModuleTpAura
import net.ccbluex.liquidbounce.gametest.harness.configure
import net.ccbluex.liquidbounce.gametest.harness.disable
import net.ccbluex.liquidbounce.gametest.harness.enable
import net.ccbluex.liquidbounce.gametest.harness.setting
import net.minecraft.core.BlockPos
import net.minecraft.world.item.Items
import net.minecraft.world.phys.Vec3
import kotlin.math.hypot

private const val TARGET_DISTANCE = 12
private const val NEAR_DISTANCE = 4
private const val RETURN_DISTANCE = 2.5
private const val FULL_HEALTH = 20f
private const val WAIT_TICKS = 300
private const val WALL_WAIT_TICKS = 60
private const val SETTLE_TICKS = 10
private const val VANILLA_REACH = 6.0
private const val THROUGH_WALL_RANGE = 3f
private const val HUSK = "{NoAI:1b,Silent:1b,PersistenceRequired:1b}"
private val HUSK_HEALTH = Regex("""(-?[\d.]+)f$""")

class TpAuraGameTest : SingleplayerGameTest({
    run("gamemode survival $playerName")
    run("difficulty easy")
    run("tp $playerName 0.5 ${origin.y} 0.5 0 0")
    val y = origin.y
    fill(BlockPos(-16, y - 1, -16), BlockPos(16, y - 1, 16), "minecraft:stone")
    fill(BlockPos(-16, y, -16), BlockPos(16, y + 5, 16), "minecraft:air")
    stock(Items.DIAMOND_SWORD, 1)
    ticks(5)
    context.restoring(ModuleTpAura) {
        configure(ModuleTpAura, "Range" to 30f, "AfterAttack" to "Return", "Hold" to 1, "AttackWithoutLooking" to true)
        teleportsAndReturns()
        strikesNearbyTarget()
        strikesThroughWall()
    }
})

private fun GameTestScope.teleportsAndReturns() {
    val start = serverPosition()
    summon("minecraft:husk", origin.south(TARGET_DISTANCE), HUSK)
    awaitServer("entity @e[type=minecraft:husk]")
    enable(ModuleTpAura)
    val farthest = awaitAttack(start, WAIT_TICKS)
    check(farthest > VANILLA_REACH) { "TpAura never moved past vanilla reach, farthest $farthest" }
    check(health() == FULL_HEALTH) { "the attack left the player with ${health()} health" }
    disable(ModuleTpAura)
    removeHusks()
    ticks(SETTLE_TICKS)
}

private fun GameTestScope.strikesNearbyTarget() {
    val start = serverPosition()
    summon("minecraft:husk", origin.north(NEAR_DISTANCE), HUSK)
    awaitServer("entity @e[type=minecraft:husk]")
    enable(ModuleTpAura)
    awaitAttack(start, WAIT_TICKS)
    check(health() == FULL_HEALTH) { "the near attack left the player with ${health()} health" }
    disable(ModuleTpAura)
    removeHusks()
    ticks(SETTLE_TICKS)
}

private fun GameTestScope.strikesThroughWall() {
    fillRoom("minecraft:stone")
    summon("minecraft:husk", origin.east(2), HUSK)
    awaitServer("entity @e[type=minecraft:husk]")
    enable(ModuleTpAura)
    ticks(WALL_WAIT_TICKS)
    check(huskHealth() == FULL_HEALTH) { "ThroughWall off still hit the husk behind a wall, health ${huskHealth()}" }
    disable(ModuleTpAura)
    configure(ModuleTpAura.setting<Any>("ThroughWall") as ValueGroup, "Enabled" to true, "Range" to THROUGH_WALL_RANGE)
    enable(ModuleTpAura)
    awaitServer("entity @e[type=minecraft:husk,nbt=!{Health:20f}]", WAIT_TICKS)
    check(health() == FULL_HEALTH) { "the through-wall attack left the player with ${health()} health" }
    disable(ModuleTpAura)
    removeHusks()
    fillRoom("minecraft:air")
    ticks(SETTLE_TICKS)
}

private fun GameTestScope.awaitAttack(start: Vec3, timeout: Int): Double {
    var farthest = 0.0
    var hurt = false
    var returned = false
    var waited = 0
    while (waited++ < timeout && !(hurt && returned)) {
        val position = serverPosition()
        val distance = hypot(position.x - start.x, position.z - start.z)
        if (distance > farthest) {
            farthest = distance
        }
        if (!hurt) {
            hurt = huskHealth() < FULL_HEALTH
        } else if (distance <= RETURN_DISTANCE) {
            returned = true
        }
        ticks(1)
    }
    check(hurt) { "TpAura never hurt the husk" }
    check(returned) { "the player did not return after the attack" }
    return farthest
}

private fun GameTestScope.fillRoom(block: String) {
    fill(origin.offset(-1, 0, -1), origin.offset(1, 2, -1), block)
    fill(origin.offset(-1, 0, 1), origin.offset(1, 2, 1), block)
    fill(origin.offset(-1, 0, -1), origin.offset(-1, 2, 1), block)
    fill(origin.offset(1, 0, -1), origin.offset(1, 2, 1), block)
    fill(origin.offset(-1, 3, -1), origin.offset(1, 3, 1), block)
}

private fun GameTestScope.huskHealth(): Float =
    query("data get entity @e[type=minecraft:husk,limit=1] Health", HUSK_HEALTH).groupValues[1].toFloat()

private fun GameTestScope.removeHusks() = run("kill @e[type=minecraft:husk]")
