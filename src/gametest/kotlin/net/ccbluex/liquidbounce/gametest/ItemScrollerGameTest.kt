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
import net.ccbluex.liquidbounce.features.module.modules.misc.ModuleItemScroller
import net.ccbluex.liquidbounce.gametest.harness.enable
import net.ccbluex.liquidbounce.gametest.restoring
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.client.gui.screens.inventory.InventoryScreen
import net.minecraft.world.item.Items

/**
 * Holding shift and the left mouse button while the cursor moves over the inventory quick-moves every hovered stack,
 * without another click.
 */
class ItemScrollerGameTest : SingleplayerGameTest(itemScroller)

private val itemScroller: GameTestScope.() -> Unit = {
    context.restoring(ModuleItemScroller) {
        run("gamemode survival $playerName")
        run("clear $playerName")
        run("item replace entity $playerName inventory.0 with minecraft:iron_ingot")
        run("item replace entity $playerName inventory.1 with minecraft:gold_ingot")
        awaitClient("the items in the main inventory") { mc ->
            val inventory = checkNotNull(mc.player).inventory
            inventory.getItem(9).`is`(Items.IRON_INGOT) && inventory.getItem(10).`is`(Items.GOLD_INGOT)
        }

        enable(ModuleItemScroller)
        client { it.gui.setScreen(InventoryScreen(checkNotNull(it.player))) }
        awaitClient("the inventory screen with both stacks") { mc ->
            val screen = mc.gui.screen() as? InventoryScreen ?: return@awaitClient false
            screen.menu.slots[9].item.`is`(Items.IRON_INGOT) && screen.menu.slots[10].item.`is`(Items.GOLD_INGOT)
        }
        ticks(1)

        val first = slotCenter(9)
        val second = slotCenter(10)

        input.holdShift()
        input.setCursorPos(first.first, first.second)
        input.holdMouse(InputConstants.MOUSE_BUTTON_LEFT)
        ticks(10)
        input.setCursorPos(second.first, second.second)
        ticks(10)
        input.releaseMouse(InputConstants.MOUSE_BUTTON_LEFT)
        input.releaseShift()

        awaitServer("items entity $playerName hotbar.0 minecraft:iron_ingot")
        awaitServer("items entity $playerName hotbar.1 minecraft:gold_ingot")
    }
}

private fun GameTestScope.slotCenter(menuSlot: Int): Pair<Double, Double> = client { mc ->
    val screen = mc.gui.screen() as AbstractContainerScreen<*>
    val slot = screen.menu.slots[menuSlot]
    val window = mc.window
    val x = (screen.leftPos + slot.x + 8.0) * window.screenWidth / window.guiScaledWidth
    val y = (screen.topPos + slot.y + 8.0) * window.screenHeight / window.guiScaledHeight
    x to y
}
