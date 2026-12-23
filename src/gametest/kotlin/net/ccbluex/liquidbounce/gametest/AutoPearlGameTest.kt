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
import net.ccbluex.liquidbounce.config.types.group.ValueGroup
import net.ccbluex.liquidbounce.event.EventListener
import net.ccbluex.liquidbounce.event.events.PacketEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.modules.misc.ModuleAutoPearl
import net.ccbluex.liquidbounce.gametest.harness.configure
import net.ccbluex.liquidbounce.gametest.harness.enable
import net.ccbluex.liquidbounce.utils.aiming.RotationsValueGroup
import net.minecraft.network.protocol.game.ServerboundUseItemPacket
import net.minecraft.world.item.Items

private const val THROW_TICKS = 60

private object ThrownViews : EventListener {
    val yaws = mutableListOf<Float>()

    @Suppress("unused")
    private val packetHandler = handler<PacketEvent> { event ->
        val packet = event.packet
        if (packet is ServerboundUseItemPacket) {
            yaws += packet.yRot
        }
    }
}

class AutoPearlGameTest : SingleplayerGameTest({
    run("gamemode survival $playerName")
    run("gamerule spawn_mobs false")
    run("tp $playerName 0.5 ${origin.y} 0.5 0 0")
    stock(Items.ENDER_PEARL, 4)

    context.restoring(ModuleAutoPearl) {
        val rotate = ModuleAutoPearl.containedValues.first { it.name == "Rotate" } as ValueGroup
        val rotations = rotate.containedValues.filterIsInstance<RotationsValueGroup>().first()
        configure(rotations, "AngleSmooth" to "Linear")
        val speeds = arrayOf("HorizontalTurnSpeed" to 8f..8f, "VerticalTurnSpeed" to 8f..8f)
        configure(rotations.angleSmooth.activeMode, *speeds)
        client { ThrownViews.yaws.clear() }
        enable(ModuleAutoPearl)

        run("summon ender_pearl 6.5 ${origin.y + 3} 0.5 {Motion:[1.0,0.3,0.0]}")
        ticks(2)
        run("summon ender_pearl -6.5 ${origin.y + 3} 0.5 {Motion:[-1.0,0.3,0.0]}")
        awaitClient("a pearl to be thrown", THROW_TICKS) { ThrownViews.yaws.isNotEmpty() }
        val yaw = client { ThrownViews.yaws.first() }
        check(yaw in -100f..-80f) { "the first pearl went to $yaw instead of the first target" }
    }
})
