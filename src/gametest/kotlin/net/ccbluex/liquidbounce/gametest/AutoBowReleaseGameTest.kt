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

import com.mojang.authlib.GameProfile
import net.ccbluex.gametest.harness.GameTestScope
import net.ccbluex.gametest.harness.SingleplayerGameTest
import net.ccbluex.gametest.harness.action.give
import net.ccbluex.liquidbounce.features.module.modules.combat.aimbot.ModuleAutoBow
import net.ccbluex.liquidbounce.features.module.modules.combat.aimbot.autobow.AutoBowAutoShootFeature
import net.ccbluex.liquidbounce.gametest.harness.configure
import net.ccbluex.liquidbounce.gametest.harness.enable
import net.ccbluex.liquidbounce.utils.client.player
import net.ccbluex.liquidbounce.utils.client.world
import net.fabricmc.fabric.api.entity.FakePlayer
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.damagesource.DamageSource
import net.minecraft.world.level.GameType
import net.minecraft.world.phys.Vec3
import java.util.UUID

class AutoBowReleaseGameTest : SingleplayerGameTest({
    context.restoring(ModuleAutoBow) {
        run("difficulty easy")
        run("gamemode survival $playerName")
        run("tp $playerName 0.5 ${origin.y} 0.5 90 0")
        configure(AutoBowAutoShootFeature, "UsePrechargedCrossbow" to true)
        enable(ModuleAutoBow)

        val y = origin.y.toDouble()
        val loaded = "crossbow[charged_projectiles=[{id:arrow}]]"
        check((1..3).any { shootsHusk(Vec3(0.5, y, 15.5), loaded) }) {
            "three bolts missed the husk beside the player's view"
        }

        input.holdKey { it.keyUse }
        try {
            check((1..3).any { shootsHusk(Vec3(0.5, y, 30.5)) }) {
                "three arrows missed the husk standing 30 blocks away"
            }
            check((1..3).any { shootsHusk(Vec3(-2.0, y, 8.5), speed = 0.1) }) {
                "three arrows missed the husk gliding past 8 blocks away"
            }
            check(shootsHoveringPlayer(Vec3(0.5, y + 4.0, 10.5))) {
                "three arrows missed the player hovering 10 blocks away"
            }
        } finally {
            input.releaseKey { it.keyUse }
        }
    }
})

private fun GameTestScope.shootsHoveringPlayer(pos: Vec3): Boolean {
    fun target() = world.players().find { it != player }

    run("clear $playerName")
    run("kill @e[type=husk]")
    val server = client { checkNotNull(it.singleplayerServer) }
    server.execute {
        val level = server.overworld()
        val target = object : FakePlayer(level, GameProfile(UUID.randomUUID(), "Hovering")) {
            override fun isInvulnerableTo(level: ServerLevel, source: DamageSource) = false
        }
        target.setGameMode(GameType.SURVIVAL)
        target.snapTo(pos)
        server.playerList.broadcastAll(ClientboundPlayerInfoUpdatePacket.createPlayerInitializing(listOf(target)))
        level.addNewPlayer(target)
    }
    awaitClient("the hovering player") { target() != null }
    give("minecraft:bow")
    give("minecraft:arrow", 3)

    return (1..120).any {
        ticks(1)
        client { target()?.let { it.health < it.maxHealth } == true }
    }
}
