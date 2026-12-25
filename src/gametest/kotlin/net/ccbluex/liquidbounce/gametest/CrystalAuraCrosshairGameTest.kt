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

import net.ccbluex.gametest.harness.SingleplayerGameTest
import net.ccbluex.gametest.harness.action.awaitAnswer
import net.ccbluex.gametest.harness.action.awaitServer
import net.ccbluex.gametest.harness.action.fill
import net.ccbluex.gametest.harness.action.setBlock
import net.ccbluex.gametest.harness.action.summon
import net.ccbluex.liquidbounce.features.module.modules.combat.crystalaura.ModuleCrystalAura
import net.ccbluex.liquidbounce.features.module.modules.combat.crystalaura.destroy.SubmoduleCrystalDestroyer
import net.ccbluex.liquidbounce.features.module.modules.combat.crystalaura.place.CrystalAuraPlaceTargetFactory
import net.ccbluex.liquidbounce.features.module.modules.combat.crystalaura.place.SubmoduleCrystalPlacer
import net.ccbluex.liquidbounce.gametest.harness.configure
import net.ccbluex.liquidbounce.gametest.harness.enable
import net.ccbluex.liquidbounce.utils.client.player
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket
import net.minecraft.world.item.Items
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.HitResult

class CrystalAuraCrosshairGameTest : SingleplayerGameTest({
    context.restoring(ModuleCrystalAura) {
        val step = origin.offset(0, 0, 3)
        run("difficulty easy")
        run("gamemode adventure $playerName")
        run("effect give $playerName resistance infinite 4")
        fill(origin.offset(-8, -1, -8), origin.offset(8, -1, 8), "crying_obsidian")
        setBlock(origin.offset(0, -1, 4), "obsidian")
        setBlock(origin.offset(3, -1, 2), "obsidian")
        summon("husk", origin.offset(2, 0, 3), "{NoAI:1b,Silent:1b}")
        stock(Items.END_CRYSTAL)

        configure(ModuleCrystalAura, "RotationMode" to "Crosshair")
        configure(SubmoduleCrystalDestroyer, "Enabled" to false)
        enable(ModuleCrystalAura)
        input.lookAt(0f, 22f)
        awaitClient("a highlight on the aimed block") { CrystalAuraPlaceTargetFactory.placementTarget != null }
        input.lookAt(0f, -22f)
        awaitClient("no highlight in the air") { CrystalAuraPlaceTargetFactory.placementTarget == null }

        configure(SubmoduleCrystalPlacer, "Range" to 4f, "OnlyAbove" to true)
        setBlock(step, "obsidian")
        run("gamemode survival $playerName")
        input.lookAt(0f, 22f)
        ticks(2)
        countingPackets(::isUnaimed) { unaimed ->
            ticks(20)
            awaitAnswer("execute unless entity @e[type=end_crystal]", "Test passed")
            setBlock(step, "air")
            ticks(20)
            awaitAnswer("execute unless entity @e[type=end_crystal]", "Test passed")

            configure(SubmoduleCrystalPlacer, "Range" to 4.5f)
            awaitServer("entity @e[type=end_crystal]")
            configure(SubmoduleCrystalDestroyer, "Enabled" to true)
            awaitAnswer("execute unless entity @e[type=husk]", "Test passed")
            check(unaimed.get() == 0) { "sent ${unaimed.get()} rotations or clicks off the crosshair" }
        }
    }
})

private fun isUnaimed(packet: Packet<*>) = when (packet) {
    is ServerboundMovePlayerPacket -> packet.hasRot
    is ServerboundUseItemOnPacket -> {
        val crosshair = player.raycastHitResult(1f, player) as? BlockHitResult
        val hit = packet.hitResult
        crosshair?.type != HitResult.Type.BLOCK ||
            crosshair.location != hit.location || crosshair.direction != hit.direction
    }
    else -> false
}
