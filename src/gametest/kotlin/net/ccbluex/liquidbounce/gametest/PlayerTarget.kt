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
import net.ccbluex.gametest.harness.action.give
import net.ccbluex.liquidbounce.utils.client.player
import net.ccbluex.liquidbounce.utils.client.world
import net.fabricmc.fabric.api.entity.FakePlayer
import net.minecraft.network.protocol.game.ClientboundPlayerInfoRemovePacket
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.damagesource.DamageSource
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.GameType
import net.minecraft.world.phys.Vec3
import java.util.UUID
import java.util.function.Supplier

private class PlayerTarget(level: ServerLevel, pos: Vec3) :
    FakePlayer(level, GameProfile(UUID.randomUUID(), "Target")) {

    @Volatile
    var hits = 0

    init {
        setGameMode(GameType.SURVIVAL)
        snapTo(pos)
        setOnGround(!level.isEmptyBlock(blockPosition().below()))
    }

    override fun hurtServer(level: ServerLevel, source: DamageSource, damage: Float): Boolean {
        hits++
        return true
    }
}

fun GameTestScope.shootsPlayer(path: (Int) -> Vec3, onTick: (Player) -> Unit = {}): Int {
    fun seen() = world.players().find { it != player }

    run("clear $playerName")
    run("kill @e[type=husk]")
    val server = client { checkNotNull(it.singleplayerServer) }
    val added = server.submit(Supplier {
        PlayerTarget(server.overworld(), path(0)).also {
            server.playerList.broadcastAll(ClientboundPlayerInfoUpdatePacket.createPlayerInitializing(listOf(it)))
            server.overworld().addNewPlayer(it)
        }
    })
    awaitClient("the target") { seen() != null }
    val target = added.join()
    give("minecraft:bow")
    give("minecraft:arrow", 3)

    for (tick in 1..120) {
        server.execute { target.setPos(path(tick)) }
        ticks(1)
        client { seen()?.let(onTick) }
        if (target.hits == 3) {
            break
        }
    }

    server.execute {
        server.overworld().removePlayerImmediately(target, Entity.RemovalReason.DISCARDED)
        server.playerList.broadcastAll(ClientboundPlayerInfoRemovePacket(listOf(target.uuid)))
    }
    awaitClient("the target to leave") { seen() == null }
    return target.hits
}
