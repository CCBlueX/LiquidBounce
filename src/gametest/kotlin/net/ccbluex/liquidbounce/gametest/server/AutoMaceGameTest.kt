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
package net.ccbluex.liquidbounce.gametest.server

import net.ccbluex.gametest.harness.GameTestScope
import net.ccbluex.gametest.harness.ServerGameTest
import net.ccbluex.gametest.harness.action.awaitServer
import net.ccbluex.gametest.harness.action.give
import net.ccbluex.liquidbounce.features.module.modules.combat.automace.ModuleAutoMace
import net.ccbluex.liquidbounce.gametest.carried
import net.ccbluex.liquidbounce.gametest.harness.disable
import net.ccbluex.liquidbounce.gametest.harness.enable
import net.ccbluex.liquidbounce.gametest.harness.setting
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.monster.zombie.Husk
import net.minecraft.world.item.Items
import kotlin.math.sqrt

private const val TARGET = "@e[type=minecraft:husk,tag=automace_test,limit=1]"
private const val TARGET_HEALTH = 300
private const val CHARGES = 16
private const val MACE_SLOT = 2
private val SETTINGS = listOf(
    "PlayersOnly", "AutoMove", "AutoSwap", "SilentRotation", "ShieldSmash", "SpearChase",
    "ElytraChase", "AirPearlStrike", "PearlBoost", "HighAltitude",
)

class AutoMaceGameTest : ServerGameTest({
    val settings = client {
        SETTINGS.associateWith { ModuleAutoMace.setting<Boolean>(it).get() }
    }
    try {
        Pursuit.entries.forEach { testSmash(it) }
    } finally {
        disable(ModuleAutoMace)
        client { settings.forEach { (name, value) -> ModuleAutoMace.setting<Boolean>(name).set(value) } }
    }
})

private enum class Pursuit(val distance: Double, val height: Int, val setting: String? = null) {
    WIND(2.4, 0),
    SPEAR(7.4, 0, "SpearChase"),
    ELYTRA(10.0, 0, "ElytraChase"),
    PEARL(7.0, 5, "AirPearlStrike"),
}

private fun GameTestScope.testSmash(pursuit: Pursuit) {
    prepareArena(pursuit)
    client {
        val enabled = setOf("AutoMove", "AutoSwap", "SilentRotation", pursuit.setting)
        for (name in SETTINGS) {
            ModuleAutoMace.setting<Boolean>(name).set(name in enabled)
        }
    }
    enable(ModuleAutoMace)
    if (pursuit == Pursuit.ELYTRA) {
        awaitClient("AutoMace to start gliding") { mc ->
            val player = checkNotNull(mc.player)
            player.isFallFlying && player.getItemBySlot(EquipmentSlot.CHEST).`is`(Items.ELYTRA)
        }
    }
    awaitClient("the $pursuit pursuit to damage the target with the mace", timeout = 120) { mc ->
        val inventory = checkNotNull(mc.player).inventory
        val target = checkNotNull(mc.level).entitiesForRendering().filterIsInstance<Husk>().singleOrNull()
        inventory.getItem(MACE_SLOT).damageValue > 0 && target != null && target.health < TARGET_HEALTH
    }
    if (pursuit == Pursuit.ELYTRA) {
        awaitClient("the player to land after the elytra strike") { mc -> checkNotNull(mc.player).onGround() }
    }
    disable(ModuleAutoMace)
    awaitServer("entity @e[type=minecraft:husk,tag=automace_test,nbt=!{Health:${TARGET_HEALTH}.0f}]")
    when (pursuit) {
        Pursuit.PEARL -> check(carried("minecraft:ender_pearl") == 1) { "expected one pearl to be thrown" }
        else -> check(carried("minecraft:wind_charge") < CHARGES) { "expected a wind charge launch" }
    }
    if (pursuit == Pursuit.ELYTRA) {
        awaitServer("items entity $playerName armor.chest minecraft:diamond_chestplate")
        awaitServer("items entity $playerName inventory.3 minecraft:elytra")
    }
}

private fun GameTestScope.prepareArena(pursuit: Pursuit) {
    val y = origin.y
    run("difficulty easy")
    run("fill -10 ${y - 1} -10 12 ${y - 1} 15 minecraft:stone")
    run("kill $TARGET")
    run("clear $playerName")
    run("gamemode survival $playerName")
    run("tp $playerName 0.5 $y 0.5 90 0")
    run("effect give $playerName instant_health 1 5 true")
    give("minecraft:iron_sword")
    if (pursuit == Pursuit.PEARL) {
        give("minecraft:ender_pearl", 2)
    } else {
        give("minecraft:wind_charge", CHARGES)
    }
    give("minecraft:mace")
    if (pursuit == Pursuit.SPEAR) {
        give("minecraft:iron_spear[enchantments={lunge:3}]")
    }
    if (pursuit == Pursuit.ELYTRA) {
        run("item replace entity $playerName armor.chest with minecraft:diamond_chestplate")
        run("item replace entity $playerName inventory.3 with minecraft:elytra")
    }
    val diagonal = if (pursuit == Pursuit.ELYTRA) pursuit.distance / sqrt(2.0) else 0.0
    val depth = if (diagonal > 0) diagonal else pursuit.distance
    val targetData = "{Tags:[\"automace_test\"],Silent:1b,PersistenceRequired:1b}"
    run("summon minecraft:husk ${0.5 + diagonal} ${y + pursuit.height} ${0.5 + depth} $targetData")
    run("attribute $TARGET minecraft:movement_speed base set 0")
    run("attribute $TARGET minecraft:max_health base set $TARGET_HEALTH")
    run("data merge entity $TARGET {Health:${TARGET_HEALTH}.0f}")
    if (pursuit == Pursuit.PEARL) {
        run("data merge entity $TARGET {NoGravity:1b,NoAI:1b,OnGround:0b}")
    }
    awaitClient("the prepared target and equipment") { mc ->
        val player = checkNotNull(mc.player)
        val target = checkNotNull(mc.level).entitiesForRendering().filterIsInstance<Husk>().singleOrNull()
        val hasMace = player.inventory.getItem(MACE_SLOT).`is`(Items.MACE)
        target?.health == TARGET_HEALTH.toFloat() && player.onGround() && hasMace
    }
    ticks(20)
}
