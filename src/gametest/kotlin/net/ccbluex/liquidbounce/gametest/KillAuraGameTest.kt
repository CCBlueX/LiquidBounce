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
import net.ccbluex.gametest.harness.action.summon
import net.ccbluex.liquidbounce.event.EventListener
import net.ccbluex.liquidbounce.event.events.PacketEvent
import net.ccbluex.liquidbounce.features.module.modules.combat.killaura.KillAuraRotationsValueGroup
import net.ccbluex.liquidbounce.features.module.modules.combat.killaura.ModuleKillAura
import net.ccbluex.liquidbounce.features.module.modules.combat.killaura.features.KillAuraAutoBlock
import net.ccbluex.liquidbounce.features.module.modules.combat.killaura.features.KillAuraFailSwing
import net.ccbluex.liquidbounce.gametest.harness.configure
import net.ccbluex.liquidbounce.gametest.harness.enable
import net.ccbluex.liquidbounce.utils.raytracing.traceFromPlayer
import net.minecraft.core.BlockPos
import net.minecraft.network.protocol.game.ServerboundAttackPacket
import net.minecraft.network.protocol.game.ServerboundInteractPacket
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket
import net.minecraft.world.entity.EntityTypes
import java.util.concurrent.CopyOnWriteArrayList

class KillAuraGameTest : SingleplayerGameTest({
    context.restoring(ModuleKillAura) {
        run("gamemode survival $playerName")
        run("difficulty easy")
        run("item replace entity $playerName weapon.offhand with minecraft:shield")
        configure(ModuleKillAura.range, "ThroughWallsRange" to 1f)

        val wall = origin.south()
        fill(wall.west(), wall.east().above(2), "minecraft:stone")
        fill(origin.north().west(), origin.north().east().above(2), "minecraft:stone")
        summon("minecraft:husk", wall.south(), "{NoAI:1b,Silent:1b,PersistenceRequired:1b}")
        awaitClient("the husk behind the wall") { mc ->
            val level = checkNotNull(mc.level)
            !level.getBlockState(wall).isAir && level.entitiesForRendering().any { it.type == EntityTypes.HUSK }
        }

        configure(KillAuraFailSwing, "Enabled" to true)
        enable(ModuleKillAura)
        val digs = digsWhileTurning()
        check(digs.isNotEmpty() && digs.all { (dug, seen) -> dug == seen }) { "FailSwing dug off its ray: $digs" }

        countingPackets({ it is ServerboundAttackPacket || it is ServerboundInteractPacket }) { clicks ->
            configure(KillAuraRotationsValueGroup, "ThroughWalls" to true)
            configure(KillAuraAutoBlock, "Enabled" to true, "PauseOnUnblock" to 2..2)
            awaitClient("AutoBlock to block at the wall") { it.player?.isBlocking == true }
            ticks(40)
            check(clicks.get() == 0) { "KillAura clicked the husk through the wall ${clicks.get()} times" }
        }

        configure(ModuleKillAura.clicker, "Technique" to "Butterfly")
        fill(wall.west(), wall.east().above(2), "minecraft:air")
        awaitServer("entity @e[type=minecraft:husk,nbt=!{Health:20f}]")
    }
})

private fun GameTestScope.digsWhileTurning(): List<Pair<BlockPos, BlockPos>> {
    val digs = CopyOnWriteArrayList<Pair<BlockPos, BlockPos>>()
    val listener = object : EventListener {}
    listener.on(PacketEvent::class.java) { event ->
        val packet = event.packet
        if (packet is ServerboundPlayerActionPacket &&
            packet.action == ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK
        ) {
            digs += packet.pos to traceFromPlayer().blockPos
        }
    }.use {
        repeat(20) {
            for (yaw in listOf(180f, 0f)) {
                input.lookAt(yaw, 0f)
                ticks(1)
            }
        }
    }
    return digs
}
