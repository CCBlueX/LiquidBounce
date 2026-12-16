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
import net.ccbluex.gametest.harness.action.query
import net.ccbluex.gametest.harness.action.setBlock
import net.ccbluex.gametest.harness.verdict.ServerReport
import net.ccbluex.liquidbounce.event.events.TransferOrigin
import net.ccbluex.liquidbounce.gametest.countingPackets
import net.minecraft.client.gui.screens.DisconnectedScreen
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket
import net.minecraft.world.level.block.Blocks

private val POSITION = Regex("""\[(-?[\d.]+)d, (-?[\d.]+)d, (-?[\d.]+)d]""")
private val SCORE = Regex("""has (\d+) """)

/**
 * The harness itself: the session has its world, refuses commands beyond it and waits for a player who reconnects,
 * and a client claiming to be where it cannot be is caught, without which no clean verdict means anything.
 */
class HarnessGameTest private constructor(private val joins: Reconnects) : ServerGameTest({
    awaitServer("block 0 -61 0 minecraft:grass_block")
    val (x, y, z) = query("data get entity $playerName Pos", POSITION).destructured
    check(x == "0.5" && y == "-60.0" && z == "0.5") { "the server has the player at $x $y $z" }

    val objective = unique("harness")
    run("scoreboard objectives add $objective dummy")
    val set = run("scoreboard players set $playerName $objective 7")
    val score = query("scoreboard players get $playerName $objective", SCORE).groupValues[1]
    check(score == "7" && server.result(set) == 7) { "the score is $score, set returned ${server.result(set)}" }
    run("scoreboard objectives remove $objective")

    expectViolation("the server to refuse stopping it") { run("stop") }

    checkMovement()

    // The session and what was built in it outlast a player who leaves and one the server drops
    val mark = origin.north(3)
    setBlock(mark, "minecraft:gold_block")
    joins.flags = countJoinFlags { reconnect() }
    awaitServer("block ${mark.x} ${mark.y} ${mark.z} minecraft:gold_block")
    drop()
    check(client { it.gui.screen() is DisconnectedScreen }) { "the drop did not end on the disconnect screen" }
    joins.flags += countJoinFlags { join() }
    awaitServer("block ${mark.x} ${mark.y} ${mark.z} minecraft:gold_block")
}) {
    constructor() : this(Reconnects())

    override val violationLevel get() = super.violationLevel + joins.flags

    private class Reconnects(var flags: Int = 0)
}

private fun GameTestScope.countJoinFlags(connect: () -> Unit): Int {
    val start = server.console.size
    connect()
    val flags = server.console.drop(start).count {
        it.report == ServerReport.FLAG && it.anticheat == "GrimAC" && it.message.startsWith("BadPacketsN ")
    }
    check(flags <= 5) { "Grim reported $flags BadPacketsN flags on reconnect" }
    return flags
}

private fun GameTestScope.checkMovement() {
    // An anticheat catches a jump five blocks up. Some
    // anticheats check only a player that moves, and one standing still sends no positions for a while.
    if (paperOnly) {
        checkCollision()
        return
    }

    input.holdKey { options -> options.keyUp }
    try {
        ticks(10)
        expectViolation("the server to catch a move 5 blocks up") {
            client { minecraft ->
                val player = checkNotNull(minecraft.player)
                val up = ServerboundMovePlayerPacket.Pos(player.x, player.y + 5, player.z, true, false)
                checkNotNull(minecraft.connection).send(up)
            }
        }
    } finally {
        input.releaseKey { options -> options.keyUp }
    }
}

private fun GameTestScope.checkCollision() {
    val wall = origin.east()
    run("gamemode survival $playerName")
    setBlock(wall, "minecraft:stone")
    awaitServer("block ${wall.x} ${wall.y} ${wall.z} minecraft:stone")
    awaitClient("the stone beside the player") {
        checkNotNull(it.level).getBlockState(wall).`is`(Blocks.STONE)
    }
    countingPackets({ it is ClientboundPlayerPositionPacket }, TransferOrigin.INCOMING) { corrections ->
        client { minecraft ->
            val inside = ServerboundMovePlayerPacket.Pos(wall.x + 0.5, wall.y.toDouble(), wall.z + 0.5, true, false)
            checkNotNull(minecraft.connection).send(inside)
        }
        awaitClient("Paper to correct a move into stone") {
            corrections.get() > 0 && checkNotNull(it.player).blockPosition() == origin
        }
    }
    awaitServer("entity @a[name=$playerName,x=0.5,y=-60,z=0.5,distance=..0.1]")
}
