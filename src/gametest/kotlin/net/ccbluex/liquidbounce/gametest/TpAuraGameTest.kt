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

import com.mojang.blaze3d.platform.InputConstants
import net.ccbluex.gametest.harness.GameTestScope
import net.ccbluex.gametest.harness.SingleplayerGameTest
import net.ccbluex.gametest.harness.action.awaitServer
import net.ccbluex.gametest.harness.action.summon
import net.ccbluex.liquidbounce.event.EventListener
import net.ccbluex.liquidbounce.event.events.TpAuraStatusEvent
import net.ccbluex.liquidbounce.features.module.modules.combat.tpaura.ModuleTpAura
import net.ccbluex.liquidbounce.gametest.harness.configure
import net.ccbluex.liquidbounce.gametest.harness.disable
import net.ccbluex.liquidbounce.gametest.harness.enable
import net.minecraft.network.protocol.game.ServerboundAttackPacket
import net.minecraft.world.item.Items
import java.util.concurrent.CopyOnWriteArrayList

private const val TARGET_DISTANCE = 12
private const val NEAR_DISTANCE = 4
private const val FAR_DISTANCE = 40
private const val AIR_HEIGHT = 10
private const val WAIT_TICKS = 300
private const val FAR_TIMEOUT = 600
private const val WALL_WAIT_TICKS = 60
private const val THROUGH_WALL_RANGE = 3f

class TpAuraGameTest : SingleplayerGameTest({
    run("gamemode survival $playerName")
    run("difficulty easy")
    run("tp $playerName 0.5 ${origin.y} 0.5 0 0")
    buildArena()
    stock(Items.DIAMOND_SWORD, 1)
    ticks(5)
    teleportsAndReturns()
    strikesNearbyTarget()
    strikesWithRotation()
    strikesWithHold()
    staysAfterAttack()
    attacksMultipleTargets(0)
    attacksMultipleTargets(10)
    strikesThroughWall()
    strikesThroughEnclosedWall()
    attacksAtRangeLimit()
    fallsBackAroundAWall()
    runsPacing("Batches", 1)
    runsPacing("Batches", 2)
    runsPacing("Burst", 1)
    runsPacing("Instant", 1)
    strikesAirborneTarget()
    attacksOnlyWhenTriggered()
    tracksStatusEvents()
    attacksMovingTarget()
    attacksWithoutPrediction()
})

private fun GameTestScope.teleportsAndReturns() {
    clearMobs()
    resetPlayer()
    context.restoring(ModuleTpAura) {
        configure(ModuleTpAura, "Range" to 30f, "AfterAttack" to "Return", "Hold" to 1)
        val start = serverPosition()
        summonHusk(origin.south(TARGET_DISTANCE))
        awaitServer("entity @e[type=minecraft:husk]")
        enable(ModuleTpAura)
        val farthest = awaitHurtTracking(start, WAIT_TICKS)
        awaitReturn(start, WAIT_TICKS)
        check(farthest > TPAURA_VANILLA_REACH) { "TpAura stopped $farthest from start" }
        check(health() == TPAURA_FULL_HEALTH) { "the attack left the player with ${health()} health" }
    }
    clearMobs()
}

private fun GameTestScope.strikesNearbyTarget() {
    clearMobs()
    resetPlayer()
    context.restoring(ModuleTpAura) {
        configure(ModuleTpAura, "Range" to 30f, "AfterAttack" to "Return", "Hold" to 1)
        val start = serverPosition()
        summonHusk(origin.north(NEAR_DISTANCE))
        awaitServer("entity @e[type=minecraft:husk]")
        enable(ModuleTpAura)
        val farthest = awaitHurtTracking(start, WAIT_TICKS)
        awaitReturn(start, WAIT_TICKS)
        check(farthest <= TPAURA_RETURN_DISTANCE) { "the near attack moved the player $farthest blocks" }
        check(health() == TPAURA_FULL_HEALTH) { "the near attack left the player with ${health()} health" }
    }
    clearMobs()
}

private fun GameTestScope.strikesWithRotation() {
    clearMobs()
    resetPlayer()
    context.restoring(ModuleTpAura) {
        configure(ModuleTpAura, "Range" to 30f, "AfterAttack" to "Return", "Hold" to 1, "AttackWithoutLooking" to false)
        val start = serverPosition()
        summonHusk(origin.south(NEAR_DISTANCE))
        awaitServer("entity @e[type=minecraft:husk]")
        enable(ModuleTpAura)
        awaitHurtTracking(start, WAIT_TICKS)
        awaitReturn(start, WAIT_TICKS)
        check(health() == TPAURA_FULL_HEALTH) { "the rotating attack left the player with ${health()} health" }
    }
    clearMobs()
}

private fun GameTestScope.strikesWithHold() {
    clearMobs()
    resetPlayer()
    context.restoring(ModuleTpAura) {
        configure(ModuleTpAura, "Range" to 30f, "AfterAttack" to "Return", "Hold" to 2)
        val start = serverPosition()
        summonHusk(origin.south(TARGET_DISTANCE))
        awaitServer("entity @e[type=minecraft:husk]")
        countingPackets({ it is ServerboundAttackPacket }) { attacks ->
            enable(ModuleTpAura)
            awaitHurtTracking(start, WAIT_TICKS)
            awaitReturn(start, WAIT_TICKS)
            check(attacks.get() == 2) { "Hold=2 sent ${attacks.get()} attacks" }
        }
        check(health() == TPAURA_FULL_HEALTH) { "the hold attack left the player with ${health()} health" }
    }
    clearMobs()
}

private fun GameTestScope.staysAfterAttack() {
    clearMobs()
    resetPlayer()
    context.restoring(ModuleTpAura) {
        configure(ModuleTpAura, "Range" to 30f, "AfterAttack" to "Stay", "Hold" to 1)
        val start = serverPosition()
        summonHusk(origin.south(TARGET_DISTANCE))
        applyResistance()
        awaitServer("entity @e[type=minecraft:husk]")
        enable(ModuleTpAura)
        awaitHurtTracking(start, WAIT_TICKS)
        ticks(20)
        val position = serverPosition()
        check(position.distanceTo(start) > TPAURA_VANILLA_REACH) { "Stay returned the player to $position" }
        check(health() == TPAURA_FULL_HEALTH) { "the stay attack left the player with ${health()} health" }
        disable(ModuleTpAura)
    }
    clearMobs()
    resetPlayer()
}

private fun GameTestScope.attacksMultipleTargets(hurtTime: Int) {
    clearMobs()
    resetPlayer()
    context.restoring(ModuleTpAura) {
        configure(ModuleTpAura, "Range" to 30f, "AfterAttack" to "Stay", "Hold" to 1)
        configure(tpAuraTarget(), "HurtTime" to hurtTime)
        summonHusk(origin.south(3))
        summon("minecraft:witch", origin.north(4), TPAURA_WITCH)
        awaitServer("entity @e[type=minecraft:husk]")
        awaitServer("entity @e[type=minecraft:witch]")
        run("damage @e[type=minecraft:husk,limit=1] 1 minecraft:generic")
        ticks(1)
        val before = huskHealth()
        check(before < TPAURA_FULL_HEALTH) { "the setup damage did not reach the husk" }
        enable(ModuleTpAura)
        if (hurtTime == 0) {
            awaitCondition("the witch to be hurt", WAIT_TICKS) { witchHealth() < TPAURA_WITCH_HEALTH }
            check(huskHealth() == before) { "HurtTime=0 hit the husk, ${huskHealth()} health" }
        } else {
            awaitCondition("the husk to be hurt again", WAIT_TICKS) { huskHealth() < before }
            ticks(15)
            check(witchHealth() == TPAURA_WITCH_HEALTH) { "HurtTime=10 hit the witch, ${witchHealth()} health" }
        }
        disable(ModuleTpAura)
    }
    clearMobs()
    resetPlayer()
}

private fun GameTestScope.strikesThroughWall() {
    clearMobs()
    resetPlayer()
    context.restoring(ModuleTpAura) {
        configure(ModuleTpAura, "Range" to 30f, "AfterAttack" to "Return", "Hold" to 1)
        fillRoom("minecraft:stone")
        summonHusk(origin.east(2))
        awaitServer("entity @e[type=minecraft:husk]")
        enable(ModuleTpAura)
        ticks(WALL_WAIT_TICKS)
        check(huskHealth() == TPAURA_FULL_HEALTH) { "ThroughWall off still hit the husk, ${huskHealth()} health" }
        disable(ModuleTpAura)
        configure(tpAuraThroughWall(), "Enabled" to true, "Range" to THROUGH_WALL_RANGE)
        enable(ModuleTpAura)
        awaitServer("entity @e[type=minecraft:husk,nbt=!{Health:20f}]", WAIT_TICKS)
        check(health() == TPAURA_FULL_HEALTH) { "the through-wall attack left ${health()} health" }
        disable(ModuleTpAura)
        fillRoom("minecraft:air")
    }
    clearMobs()
}

private fun GameTestScope.strikesThroughEnclosedWall() {
    clearMobs()
    resetPlayer()
    context.restoring(ModuleTpAura) {
        configure(ModuleTpAura, "Range" to 30f, "AfterAttack" to "Return", "Hold" to 1)
        fillEnclosedBox("minecraft:stone")
        summonHusk(origin.offset(3, 0, 0))
        awaitServer("entity @e[type=minecraft:husk]")
        enable(ModuleTpAura)
        ticks(WALL_WAIT_TICKS)
        check(huskHealth() == TPAURA_FULL_HEALTH) { "ThroughWall off hit a husk inside a box" }
        disable(ModuleTpAura)
        configure(tpAuraThroughWall(), "Enabled" to true, "Range" to 2f)
        enable(ModuleTpAura)
        ticks(WALL_WAIT_TICKS)
        check(huskHealth() == TPAURA_FULL_HEALTH) { "Range=2 hit a husk behind two blocks of wall" }
        disable(ModuleTpAura)
        configure(tpAuraThroughWall(), "Range" to THROUGH_WALL_RANGE)
        enable(ModuleTpAura)
        awaitServer("entity @e[type=minecraft:husk,nbt=!{Health:20f}]", WAIT_TICKS)
        check(health() == TPAURA_FULL_HEALTH) { "the enclosed attack left ${health()} health" }
        disable(ModuleTpAura)
        fillEnclosedBox("minecraft:air")
    }
    clearMobs()
}

private fun GameTestScope.attacksAtRangeLimit() {
    clearMobs()
    resetPlayer()
    context.restoring(ModuleTpAura) {
        configure(ModuleTpAura, "Range" to 10f, "AfterAttack" to "Return", "Hold" to 1)
        val start = serverPosition()
        summonHusk(origin.south(TARGET_DISTANCE))
        awaitServer("entity @e[type=minecraft:husk]")
        enable(ModuleTpAura)
        ticks(WALL_WAIT_TICKS)
        check(huskHealth() == TPAURA_FULL_HEALTH) { "Range=10 reached a husk 12 blocks away" }
        configure(ModuleTpAura, "Range" to 20f)
        val farthest = awaitHurtTracking(start, WAIT_TICKS)
        awaitReturn(start, WAIT_TICKS)
        check(farthest > TPAURA_VANILLA_REACH) { "Range=20 did not teleport to the target, farthest $farthest" }
        disable(ModuleTpAura)
    }
    clearMobs()
}

private fun GameTestScope.fallsBackAroundAWall() {
    clearMobs()
    resetPlayer()
    stock(Items.DIAMOND_SWORD, 1)
    context.restoring(ModuleTpAura) {
        configure(ModuleTpAura, "Range" to 30f, "AfterAttack" to "Return", "Hold" to 4, "FallbackReturn" to true)
        val start = serverPosition()
        summonHusk(origin.south(TARGET_DISTANCE))
        applyResistance()
        awaitServer("entity @e[type=minecraft:husk]")
        enable(ModuleTpAura)
        awaitHurtTracking(start, WAIT_TICKS)
        fillFallbackWall("minecraft:stone")
        awaitReturn(start, 400)
        check(health() == TPAURA_FULL_HEALTH) { "the fallback return left ${health()} health" }
        disable(ModuleTpAura)
        fillFallbackWall("minecraft:air")
    }
    clearMobs()
    resetPlayer()
}

private fun GameTestScope.runsPacing(pacing: String, perTick: Int) {
    clearMobs()
    resetPlayer()
    context.restoring(ModuleTpAura) {
        configure(ModuleTpAura, "Range" to 50f, "AfterAttack" to "Return", "Hold" to 1)
        configure(tpAuraSteps(), "Pacing" to pacing, "PerTick" to perTick)
        val start = serverPosition()
        summonHusk(origin.south(FAR_DISTANCE))
        awaitServer("entity @e[type=minecraft:husk]")
        enable(ModuleTpAura)
        val farthest = awaitHurtTracking(start, FAR_TIMEOUT)
        awaitReturn(start, FAR_TIMEOUT)
        check(farthest > FAR_DISTANCE - TPAURA_VANILLA_REACH) { "$pacing/$perTick stopped at $farthest" }
        check(health() == TPAURA_FULL_HEALTH) { "$pacing/$perTick left ${health()} health" }
    }
    clearMobs()
}

private fun GameTestScope.strikesAirborneTarget() {
    clearMobs()
    resetPlayer()
    context.restoring(ModuleTpAura) {
        configure(ModuleTpAura, "Range" to 30f, "AfterAttack" to "Return", "Hold" to 1)
        val start = serverPosition()
        summonHusk(origin.above(AIR_HEIGHT), TPAURA_HUSK_AIR)
        awaitServer("entity @e[type=minecraft:husk]")
        enable(ModuleTpAura)
        ticks(WALL_WAIT_TICKS)
        check(huskHealth() == TPAURA_FULL_HEALTH) { "AirTargets off hit a floating husk" }
        disable(ModuleTpAura)
        configure(tpAuraTarget(), "AirTargets" to true)
        enable(ModuleTpAura)
        val farthest = awaitHurtTracking(start, WAIT_TICKS)
        awaitReturn(start, WAIT_TICKS)
        check(farthest > TPAURA_VANILLA_REACH) { "AirTargets did not reach the floating husk, farthest $farthest" }
        check(health() == TPAURA_FULL_HEALTH) { "the airborne attack left ${health()} health" }
        disable(ModuleTpAura)
    }
    clearMobs()
}

private fun GameTestScope.attacksOnlyWhenTriggered() {
    clearMobs()
    resetPlayer()
    context.restoring(ModuleTpAura) {
        configure(ModuleTpAura, "Range" to 30f, "AfterAttack" to "Return", "Hold" to 1)
        configure(tpAuraManual(), "Enabled" to true)
        val start = serverPosition()
        summonHusk(origin.south(TARGET_DISTANCE))
        awaitServer("entity @e[type=minecraft:husk]")
        enable(ModuleTpAura)
        ticks(50)
        check(huskHealth() == TPAURA_FULL_HEALTH) { "AttackManually attacked without a trigger" }
        check(serverPosition().distanceTo(start) <= 0.5) { "AttackManually moved before the trigger" }
        input.holdMouse(InputConstants.MOUSE_BUTTON_LEFT)
        ticks(1)
        input.releaseMouse(InputConstants.MOUSE_BUTTON_LEFT)
        awaitHurtTracking(start, WAIT_TICKS)
        awaitReturn(start, WAIT_TICKS)
        check(health() == TPAURA_FULL_HEALTH) { "the manual attack left ${health()} health" }
        disable(ModuleTpAura)
    }
    clearMobs()
}

private fun GameTestScope.tracksStatusEvents() {
    clearMobs()
    resetPlayer()
    val statuses = CopyOnWriteArrayList<TpAuraStatusEvent>()
    val listener = object : EventListener {}
    context.restoring(ModuleTpAura) {
        configure(ModuleTpAura, "Range" to 30f, "AfterAttack" to "Return", "Hold" to 1)
        val start = serverPosition()
        summonHusk(origin.south(TARGET_DISTANCE))
        awaitServer("entity @e[type=minecraft:husk]")
        listener.on(TpAuraStatusEvent::class.java) { statuses += it }.use {
            enable(ModuleTpAura)
            awaitHurtTracking(start, WAIT_TICKS)
            awaitReturn(start, WAIT_TICKS)
        }
        disable(ModuleTpAura)
        val phases = statuses.mapNotNull { it.phase }.toSet()
        check(statuses.any { it.target == "Husk" }) { "no status named the husk" }
        check("approach" in phases && "attack" in phases && "return" in phases) { "phases were $phases" }
        check(statuses.any { it.hits >= 1 && it.total >= 1 }) { "no status recorded a hit" }
    }
    clearMobs()
}

private fun GameTestScope.attacksMovingTarget() {
    clearMobs()
    resetPlayer()
    context.restoring(ModuleTpAura) {
        configure(ModuleTpAura, "Range" to 30f, "AfterAttack" to "Return", "Hold" to 1)
        val start = serverPosition()
        val y = origin.y
        summonHusk(origin.south(TARGET_DISTANCE))
        awaitServer("entity @e[type=minecraft:husk]")
        enable(ModuleTpAura)
        var hurt = false
        var step = 0
        while (!hurt && step < WAIT_TICKS) {
            if (step < 70) {
                run("tp @e[type=minecraft:husk,limit=1] ${(0.5 + step * 0.1)} $y ${origin.z + 12.5}")
            }
            step++
            ticks(1)
            hurt = huskHealth() < TPAURA_FULL_HEALTH
        }
        check(hurt) { "TpAura never hit the moving husk" }
        awaitReturn(start, WAIT_TICKS)
        check(health() == TPAURA_FULL_HEALTH) { "the moving attack left ${health()} health" }
        disable(ModuleTpAura)
    }
    clearMobs()
}

private fun GameTestScope.attacksWithoutPrediction() {
    clearMobs()
    resetPlayer()
    context.restoring(ModuleTpAura) {
        configure(ModuleTpAura, "Range" to 30f, "AfterAttack" to "Return", "Hold" to 1)
        configure(tpAuraPrediction(), "Enabled" to false)
        val start = serverPosition()
        summonHusk(origin.south(TARGET_DISTANCE))
        awaitServer("entity @e[type=minecraft:husk]")
        enable(ModuleTpAura)
        awaitHurtTracking(start, WAIT_TICKS)
        awaitReturn(start, WAIT_TICKS)
        check(health() == TPAURA_FULL_HEALTH) { "the attack without prediction left ${health()} health" }
        disable(ModuleTpAura)
    }
    clearMobs()
}
