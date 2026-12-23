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

package net.ccbluex.liquidbounce.deeplearn.motion

import net.ccbluex.liquidbounce.test.MinecraftBootstrap
import net.minecraft.core.BlockPos
import net.minecraft.world.phys.Vec3
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.TestInstance
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PlayerActionsTest {

    @BeforeAll
    fun setUp() = MinecraftBootstrap.ensureInitialized()

    @Test
    fun `swings and placed blocks are what the network was trained with`() {
        val actions = PlayerActions()
        val swung = hashSetOf<UUID>()
        val players = mutableListOf<PlayerTick>()
        var actual = emptyMap<UUID, PlayerTick>()
        var tick = -1

        for (line in fixture("actions")) {
            when (line[0]) {
                "tick" -> {
                    tick++
                    swung.clear()
                    players.clear()
                    actual = emptyMap()
                }
                "swing" -> swung += uuid(line[1].toInt())
                "change" -> {
                    val (x, y, z) = line.subList(1, 4).map { it.toInt() }
                    actions.changeBlock(BlockPos(x, y, z), blockState(line[4]), blockState(line[5]))
                }
                "player" -> players += playerTick(
                    id = line[1].toInt(),
                    pos = Vec3(line[2].toDouble(), line[3].toDouble(), line[4].toDouble()),
                    yRot = line[5].toFloat(),
                    xRot = line[6].toFloat(),
                    isSneaking = line[7].toBoolean(),
                    mainHand = HeldItemClass.entries[line[8].toInt()],
                )
                "expect" -> {
                    if (actual.isEmpty()) {
                        actual = actions.tick(players, swung).associateBy { it.id }
                    }
                    val player = actual.getValue(uuid(line[1].toInt()))
                    val name = "player ${line[1]} in tick $tick"
                    assertEquals(line[2].toFloat(), player.swing, 1e-6f, "swing of $name")
                    assertEquals(line[3].toBoolean(), PlayerFlag.SWINGING in player, "$name swings")
                    assertEquals(line[4].toBoolean(), PlayerFlag.PLACING_BLOCK in player, "$name places a block")
                }
            }
        }
    }
}
