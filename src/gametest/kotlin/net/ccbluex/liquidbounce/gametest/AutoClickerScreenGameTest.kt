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
import net.ccbluex.gametest.harness.ServerGameTest
import net.ccbluex.gametest.harness.SingleplayerGameTest
import net.ccbluex.gametest.harness.action.aim
import net.ccbluex.gametest.harness.action.awaitServer
import net.ccbluex.gametest.harness.action.setBlock
import net.ccbluex.liquidbounce.config.types.group.ValueGroup
import net.ccbluex.liquidbounce.features.module.modules.combat.autoclicker.ModuleAutoClicker
import net.ccbluex.liquidbounce.gametest.harness.configure
import net.ccbluex.liquidbounce.gametest.harness.enable
import net.ccbluex.liquidbounce.gametest.harness.setting
import net.minecraft.client.gui.screens.inventory.ContainerScreen
import net.minecraft.network.protocol.game.ServerboundPunchPacket
import net.minecraft.world.phys.BlockHitResult

private const val LEFT_BUTTON = InputConstants.MOUSE_BUTTON_LEFT

class AutoClickerScreenGameTest : SingleplayerGameTest(autoClickerScreen)

class AutoClickerScreenServerGameTest : ServerGameTest(autoClickerScreen)

private val autoClickerScreen: GameTestScope.() -> Unit = {
    context.restoring(ModuleAutoClicker) {
        enable(ModuleAutoClicker)
        configure(ModuleAutoClicker.setting<Any>("Use") as ValueGroup, "Enabled" to true)
        client { it.mouseHandler.grabMouse() }

        val chest = origin.east()
        setBlock(chest, "minecraft:chest")
        awaitServer("block ${chest.x} ${chest.y} ${chest.z} minecraft:chest")
        aim(chest)
        awaitClient("the chest under the crosshair") { (it.hitResult as? BlockHitResult)?.blockPos == chest }

        input.holdKeyFor({ it.keyUse }, 1)
        awaitClient("the chest to be open") { it.gui.screen() is ContainerScreen }
        repeat(3) {
            input.holdKeyFor({ it.keyUse }, 2)
            ticks(2)
        }
        check(client { it.options.keyUse.clickCount } == 0) { "use presses queued behind the chest screen" }

        input.pressKey { it.keyInventory }
        awaitClient("the chest to be closed") { it.gui.screen() == null }
        ticks(4)
        check(client { it.gui.screen() == null }) { "the chest opened again after it was closed" }

        input.lookAt(0.0f, -90.0f)
        ticks(2)
        countingPackets({ it is ServerboundPunchPacket }) { hits ->
            input.holdMouse(LEFT_BUTTON)
            ticks(40)
            input.releaseMouse(LEFT_BUTTON)
            check(hits.get() >= 2) { "the AutoClicker sent ${hits.get()} hits in 40 ticks without a screen" }
        }

        val clicker = ModuleAutoClicker.UseButton.clicker
        configure(clicker, "Technique" to "Constant", "CPS" to 5..5)
        ticks(2)
        val planned = client { (1..20).sumOf { clicker.getClickAmount(it) } }
        check(planned == 5) { "the AutoClicker plans $planned clicks in 20 ticks at 5 CPS" }
    }
}
