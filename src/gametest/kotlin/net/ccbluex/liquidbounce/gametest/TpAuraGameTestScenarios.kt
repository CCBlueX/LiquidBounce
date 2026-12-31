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
import net.ccbluex.gametest.harness.action.awaitServer
import net.ccbluex.liquidbounce.event.EventListener
import net.ccbluex.liquidbounce.event.events.TpAuraStatusEvent
import net.ccbluex.liquidbounce.features.module.modules.combat.tpaura.ModuleTpAura
import net.ccbluex.liquidbounce.gametest.harness.configure
import net.ccbluex.liquidbounce.gametest.harness.disable
import net.ccbluex.liquidbounce.gametest.harness.enable
import net.ccbluex.liquidbounce.utils.navigation.teleport.TeleportManager
import net.minecraft.world.item.Items
import java.util.concurrent.CopyOnWriteArrayList

internal fun GameTestScope.fallsBackAroundAWall() {
    clearMobs()
    resetPlayer()
    stock(Items.DIAMOND_SWORD, 1)
    context.restoring(ModuleTpAura) {
        configure(ModuleTpAura, "Range" to 30f, "AfterAttack" to "Return", "Swings" to 4, "FallbackReturn" to true)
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

internal fun GameTestScope.runsPacing(pacing: String, perTick: Int) {
    clearMobs()
    resetPlayer()
    context.restoring(ModuleTpAura) {
        configure(ModuleTpAura, "Range" to 50f, "AfterAttack" to "Return", "Swings" to 1)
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

internal fun GameTestScope.strikesAirborneTarget() {
    clearMobs()
    resetPlayer()
    context.restoring(ModuleTpAura) {
        configure(ModuleTpAura, "Range" to 30f, "AfterAttack" to "Return", "Swings" to 1)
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

internal fun GameTestScope.attacksOnlyWhenTriggered() {
    clearMobs()
    resetPlayer()
    context.restoring(ModuleTpAura) {
        configure(ModuleTpAura, "Range" to 30f, "AfterAttack" to "Return", "Swings" to 1)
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

internal fun GameTestScope.tracksStatusEvents() {
    clearMobs()
    resetPlayer()
    val statuses = CopyOnWriteArrayList<TpAuraStatusEvent>()
    val listener = object : EventListener {}
    context.restoring(ModuleTpAura) {
        configure(ModuleTpAura, "Range" to 30f, "AfterAttack" to "Return", "Swings" to 1)
        val start = serverPosition()
        summonHusk(origin.south(TARGET_DISTANCE))
        awaitServer("entity @e[type=minecraft:husk]")
        listener.on(TpAuraStatusEvent::class.java) { statuses += it }.use {
            enable(ModuleTpAura)
            awaitHurtTracking(start, WAIT_TICKS)
            awaitReturn(start, WAIT_TICKS)
            ticks(2)
        }
        disable(ModuleTpAura)
        val phases = statuses.mapNotNull { it.phase }.toSet()
        check(statuses.any { it.target == "Husk" }) { "no status named the husk" }
        check("approach" in phases && "attack" in phases && "return" in phases) { "phases were $phases" }
        check(statuses.any { it.hits >= 1 && it.total >= 1 }) { "no status recorded a hit" }
    }
    clearMobs()
}

internal fun GameTestScope.attacksMovingTarget() {
    clearMobs()
    resetPlayer()
    context.restoring(ModuleTpAura) {
        configure(ModuleTpAura, "Range" to 30f, "AfterAttack" to "Return", "Swings" to 1)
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

internal fun GameTestScope.spraysMovingTarget() {
    clearMobs()
    resetPlayer()
    context.restoring(ModuleTpAura) {
        configure(ModuleTpAura, "Range" to 30f, "AfterAttack" to "Return", "Swings" to 1)
        configure(tpAuraSpray(), "Enabled" to true, "PreviewProbes" to false, "MaxProbes" to 4)
        val start = serverPosition()
        summonHusk(origin.south(TARGET_DISTANCE))
        awaitServer("entity @e[type=minecraft:husk]")
        enable(ModuleTpAura)
        var hurt = false
        var step = 0
        while (!hurt && step < WAIT_TICKS) {
            val x = 0.5 + (step % 20) * 0.75 - 6.5
            run("tp @e[type=minecraft:husk,limit=1] $x ${origin.y} ${origin.z + TARGET_DISTANCE + 0.5}")
            step++
            ticks(1)
            hurt = huskHealth() < TPAURA_FULL_HEALTH
        }
        check(hurt) { "spray never hit the fast moving husk" }
        awaitReturn(start, WAIT_TICKS)
        check(health() == TPAURA_FULL_HEALTH) { "the spray attack left ${health()} health" }
        disable(ModuleTpAura)
    }
    clearMobs()
    resetPlayer()
}

internal fun GameTestScope.spraysNearAWall() {
    clearMobs()
    resetPlayer()
    context.restoring(ModuleTpAura) {
        configure(ModuleTpAura, "Range" to 30f, "AfterAttack" to "Return", "Swings" to 1)
        configure(tpAuraSpray(), "Enabled" to true, "PreviewProbes" to false, "MaxProbes" to 4)
        val start = serverPosition()
        fillWallSegment("minecraft:stone")
        summonHusk(origin.south(TARGET_DISTANCE))
        awaitServer("entity @e[type=minecraft:husk]")
        enable(ModuleTpAura)
        var hurt = false
        var step = 0
        while (!hurt && step < WAIT_TICKS) {
            val x = 0.5 + (step % 20) * 0.75 - 6.5
            run("tp @e[type=minecraft:husk,limit=1] $x ${origin.y} ${origin.z + TARGET_DISTANCE + 0.5}")
            step++
            ticks(1)
            hurt = huskHealth() < TPAURA_FULL_HEALTH
        }
        check(hurt) { "spray never hit the husk moving beside the wall" }
        awaitReturn(start, WAIT_TICKS)
        val server = serverPosition()
        val client = context.playerPosition()
        check(client.distanceTo(server) <= 2.0) {
            "the spray near the wall left the client at $client while the server is at $server"
        }
        check(health() == TPAURA_FULL_HEALTH) { "the walled spray attack left ${health()} health" }
        disable(ModuleTpAura)
        fillWallSegment("minecraft:air")
    }
    clearMobs()
    resetPlayer()
}

internal fun GameTestScope.attacksWithoutPrediction() {
    clearMobs()
    resetPlayer()
    context.restoring(ModuleTpAura) {
        configure(ModuleTpAura, "Range" to 30f, "AfterAttack" to "Return", "Swings" to 1)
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

internal fun GameTestScope.replansAfterTargetMoves() {
    clearMobs()
    resetPlayer()
    context.restoring(ModuleTpAura) {
        configure(ModuleTpAura, "Range" to 30f, "AfterAttack" to "Return", "Swings" to 2)
        val start = serverPosition()
        summonHusk(origin.south(TARGET_DISTANCE))
        awaitServer("entity @e[type=minecraft:husk]")
        enable(ModuleTpAura)
        awaitHurtTracking(start, WAIT_TICKS)
        val before = huskHealth()
        run("tp @e[type=minecraft:husk,limit=1] ${origin.x + 0.5} ${origin.y} ${origin.z + 20.5}")
        awaitCondition("the moved husk to be hurt again", WAIT_TICKS) { huskHealth() < before }
        awaitReturn(start, WAIT_TICKS)
        check(health() == TPAURA_FULL_HEALTH) { "the replanned attack left ${health()} health" }
        disable(ModuleTpAura)
    }
    clearMobs()
    resetPlayer()
}

internal fun GameTestScope.releasesHoldWhenFallbackFails() {
    clearMobs()
    resetPlayer()
    stock(Items.DIAMOND_SWORD, 1)
    context.restoring(ModuleTpAura) {
        configure(
            ModuleTpAura,
            "Range" to 30f,
            "AfterAttack" to "Return",
            "Swings" to 10,
            "FallbackReturn" to true,
        )
        val start = serverPosition()
        summonHusk(origin.south(TARGET_DISTANCE))
        applyResistance()
        awaitServer("entity @e[type=minecraft:husk]")
        enable(ModuleTpAura)
        awaitHurtTracking(start, WAIT_TICKS)
        fillTargetShell("minecraft:stone")
        awaitCondition("the failed fallback to release the hold", 400) {
            context.fromClient { !TeleportManager.teleports.holds(TeleportManager.owner(ModuleTpAura)) }
        }
        disable(ModuleTpAura)
        ticks(5)
        val server = serverPosition()
        val client = context.playerPosition()
        check(client.distanceTo(server) <= 2.0) {
            "the failed fallback left the client at $client while the server is at $server"
        }
        check(server.distanceTo(start) > TPAURA_VANILLA_REACH) { "the failed fallback moved the server to $server" }
        fillTargetShell("minecraft:air")
    }
    clearMobs()
    resetPlayer()
}
