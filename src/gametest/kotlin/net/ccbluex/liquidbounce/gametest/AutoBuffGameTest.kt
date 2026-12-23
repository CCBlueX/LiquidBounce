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

import net.ccbluex.fastutil.enumSetAllOf
import net.ccbluex.fastutil.enumSetOf
import net.ccbluex.gametest.harness.GameTestScope
import net.ccbluex.gametest.harness.SingleplayerGameTest
import net.ccbluex.liquidbounce.config.types.group.ModeValueGroup
import net.ccbluex.liquidbounce.features.module.modules.misc.ModuleEasyPearl
import net.ccbluex.liquidbounce.features.module.modules.player.autobuff.ModuleAutoBuff
import net.ccbluex.liquidbounce.features.module.modules.player.autobuff.features.Pot
import net.ccbluex.liquidbounce.gametest.harness.configure
import net.ccbluex.liquidbounce.gametest.harness.enable
import net.ccbluex.liquidbounce.gametest.harness.setting
import net.ccbluex.liquidbounce.utils.aiming.RotationManager
import net.minecraft.world.entity.projectile.throwableitemprojectile.AbstractThrownPotion
import net.minecraft.world.item.Item
import net.minecraft.world.item.Items

private const val SPLASH_POTION = "minecraft:splash_potion"

class AutoBuffGameTest : SingleplayerGameTest({
    context.restoring(ModuleAutoBuff, ModuleEasyPearl) {
        run("gamemode survival $playerName")
        run("gamerule minecraft:natural_health_regeneration false")
        configure(Pot, "Trigger" to enumSetOf(Pot.Trigger.USE_KEY))
        val angleSmooth = ModuleAutoBuff.Rotations.setting<Any>("AngleSmooth") as ModeValueGroup<*>
        configure(angleSmooth.activeMode, "VerticalTurnSpeed" to 10f..10f)
        enable(ModuleAutoBuff)

        throwsHeldPotionOnUse()
        keepsPotionOfLeftSlot()
        leavesHarmfulPotionToPlayer()
        throwsOnceWithBothTriggers()
        keepsLingeringPotion()
        keepsPotionWhileEating()
        eatsFromOffhand(Items.SNOWBALL, "minecraft:snowball")
        eatsFromOffhand(Items.COBBLESTONE, "minecraft:cobblestone")
        keepsAppleWithoutFreeSlot()
        leavesOffhandPotionWithEasyPearl()
    }
})

private fun GameTestScope.throwsHeldPotionOnUse() {
    hold("strong_healing", 40)
    run("item replace entity $playerName weapon.offhand with minecraft:snowball")
    run("damage $playerName 10")
    ticks(40)
    check(carried(SPLASH_POTION) == 40) { "a potion was thrown without the use key" }

    input.holdKeyFor({ it.keyUse }, 9)
    ticks(40)
    check(carried(SPLASH_POTION) == 39) { "one press used ${40 - carried(SPLASH_POTION)} potions" }
    check(carried(SPLASH_POTION, "hotbar.0") == 2) { "Refill did not restock the slot" }
    check(health() > 15f) { "the thrown potion left the player at ${health()} health" }
    check(carried("minecraft:snowball", "weapon.offhand") == 1) { "the offhand was used too" }
    check(client { RotationManager.currentRotation == null && checkNotNull(it.player).xRot == 0f }) {
        "the view did not come back"
    }
}

private fun GameTestScope.keepsPotionOfLeftSlot() {
    hold("swiftness", 16)
    input.pressKey { it.keyUse }
    ticks(2)
    check(client { RotationManager.currentRotation } != null) { "AutoBuff did not turn for the throw" }
    input.pressKey { it.keyHotbarSlots[1] }
    ticks(40)
    check(carried(SPLASH_POTION) == 16) { "a potion was thrown after the player left its slot" }
}

private fun GameTestScope.leavesHarmfulPotionToPlayer() {
    hold("slowness", 16)
    input.pressKey { it.keyUse }
    awaitClient("the slowness potion to fly ahead") { mc ->
        checkNotNull(mc.level).entitiesForRendering().any {
            it is AbstractThrownPotion && it.deltaMovement.horizontalDistance() > 0.35
        }
    }
    check(carried(SPLASH_POTION) == 15) { "one press used ${16 - carried(SPLASH_POTION)} potions" }
}

private fun GameTestScope.throwsOnceWithBothTriggers() {
    hold("strong_healing", 16)
    run("damage $playerName 12")
    awaitClient("low health") { checkNotNull(it.player).health < 8f }
    input.pressKey { it.keyUse }
    configure(Pot, "Trigger" to enumSetAllOf<Pot.Trigger>())
    ticks(40)
    check(carried(SPLASH_POTION) == 15) { "one press used ${16 - carried(SPLASH_POTION)} potions" }
}

private fun GameTestScope.keepsLingeringPotion() {
    configure(Pot, "Trigger" to enumSetOf(Pot.Trigger.NEEDED))
    hold("strong_healing", 1, Items.LINGERING_POTION)
    run("damage $playerName 8")
    ticks(40)
    check(carried("minecraft:lingering_potion") == 1) { "AutoBuff used the lingering potion as a drink" }
}

private fun GameTestScope.keepsPotionWhileEating() {
    configure(Pot, "Trigger" to enumSetOf(Pot.Trigger.USE_KEY))
    hold("strong_healing", 16)
    run("item replace entity $playerName weapon.offhand with minecraft:golden_apple")
    awaitClient("AutoBuff to eat the golden apple") { checkNotNull(it.player).absorptionAmount > 0f }
    check(carried(SPLASH_POTION) == 16) { "eating used ${16 - carried(SPLASH_POTION)} potions" }
}

private fun GameTestScope.eatsFromOffhand(item: Item, id: String) {
    run("effect clear $playerName")
    run("effect give $playerName instant_health 1 10")
    stock(item, 16)
    input.pressKey { it.keyHotbarSlots[0] }
    input.lookAt(0f, 60f)
    awaitClient("full health") { mc -> checkNotNull(mc.player).let { it.health == it.maxHealth } }
    run("item replace entity $playerName weapon.offhand with minecraft:golden_apple")
    run("damage $playerName 14")
    awaitClient("AutoBuff to eat the golden apple") { checkNotNull(it.player).absorptionAmount > 0f }
    check(carried(id) == 16) { "eating used ${16 - carried(id)} of $id" }
    input.lookAt(0f, 0f)
}

private fun GameTestScope.keepsAppleWithoutFreeSlot() {
    run("effect clear $playerName")
    run("effect give $playerName instant_health 1 10")
    stock(Items.SNOWBALL, 9 * 16)
    awaitClient("full health") { mc -> checkNotNull(mc.player).let { it.health == it.maxHealth } }
    run("item replace entity $playerName weapon.offhand with minecraft:golden_apple")
    run("damage $playerName 14")
    ticks(60)
    check(carried("minecraft:snowball") == 9 * 16) { "AutoBuff threw snowballs" }
    check(carried("minecraft:golden_apple", "weapon.offhand") == 1) { "AutoBuff skipped the main hand" }
}

private fun GameTestScope.leavesOffhandPotionWithEasyPearl() {
    hold("strong_healing", 1)
    run("item replace entity $playerName weapon.offhand from entity $playerName hotbar.0")
    run("item replace entity $playerName hotbar.0 with minecraft:ender_pearl")
    awaitClient("the pearl in hand") { checkNotNull(it.player).mainHandItem.`is`(Items.ENDER_PEARL) }
    enable(ModuleEasyPearl)
    input.lookAt(0f, 5f)
    input.holdKeyFor({ it.keyUse }, 3)
    awaitClient("EasyPearl to throw") { checkNotNull(it.player).mainHandItem.isEmpty }
    ticks(20)
    check(carried(SPLASH_POTION, "weapon.offhand") == 1) { "AutoBuff threw the potion in the offhand too" }
}

private fun GameTestScope.hold(potion: String, count: Int, item: Item = Items.SPLASH_POTION) {
    stock(item, count, "[potion_contents={potion:\"minecraft:$potion\"},max_stack_size=2]")
    input.pressKey { it.keyHotbarSlots[0] }
}
