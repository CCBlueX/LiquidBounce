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
import net.ccbluex.liquidbounce.features.module.modules.movement.inventorymove.ModuleInventoryMove
import net.ccbluex.liquidbounce.gametest.harness.enable
import net.minecraft.client.KeyMapping
import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.gui.components.CycleButton
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.components.events.GuiEventListener
import net.minecraft.client.gui.screens.inventory.InventoryScreen
import net.minecraft.client.gui.screens.recipebook.RecipeBookComponent
import net.minecraft.world.inventory.RecipeBookType
import net.minecraft.world.item.Items

class InventoryMoveGameTest : SingleplayerGameTest({
    context.restoring(ModuleInventoryMove) {
        run("gamemode survival $playerName")
        run("clear $playerName")
        run("item replace entity $playerName inventory.0 with minecraft:iron_ingot")
        awaitClient("the item in the main inventory") {
            checkNotNull(it.player).inventory.getItem(9).`is`(Items.IRON_INGOT)
        }
        enable(ModuleInventoryMove)
        client { it.gui.setScreen(InventoryScreen(checkNotNull(it.player))) }
        ticks(2)

        val slot = slotCenter(9)
        input.setCursorPos(slot.first, slot.second)
        ticks(1)
        input.pressMouse(InputConstants.MOUSE_BUTTON_LEFT)
        awaitClient("the item on the cursor") {
            checkNotNull(it.player).containerMenu.carried.`is`(Items.IRON_INGOT)
        }

        input.holdKey { it.keyJump }
        ticks(2)
        check(client { it.options.keyJump.isDown }) { "the jump key did not reach the player" }
        input.releaseKey { it.keyJump }
        ticks(2)
        check(client { checkNotNull(it.player).containerMenu.carried.`is`(Items.IRON_INGOT) }) {
            "the jump clicked the slot"
        }
        check(!client { it.options.keyJump.isDown }) { "the jump key stayed down" }

        val forwardKey = client { it.options.keyUp.saveString() }
        val focused = client { checkNotNull(it.gui.screen()).focused }
        bindForward("key.keyboard.up")
        try {
            input.holdKey { it.keyUp }
            ticks(2)
            check(client { it.options.keyUp.isDown }) { "the arrow key did not reach the player" }
            check(client { it.lastInputType.isMouse }) { "walking with the arrow keys hid the cursor" }
            check(client { checkNotNull(it.gui.screen()).focused === focused }) { "the arrow key moved the focus" }
        } finally {
            input.releaseKey { it.keyUp }
            bindForward(forwardKey)
        }

        clickRecipeBook { it as? CycleButton<*> }
        val isFiltering = client { checkNotNull(it.player).recipeBook.isFiltering(RecipeBookType.CRAFTING) }
        input.holdKey { it.keyJump }
        ticks(2)
        check(client { it.options.keyJump.isDown }) { "the clicked filter button took the jump key" }
        input.releaseKey { it.keyJump }
        ticks(1)
        check(client { checkNotNull(it.player).recipeBook.isFiltering(RecipeBookType.CRAFTING) } == isFiltering) {
            "the jump pressed the filter button"
        }

        clickRecipeBook { it as? EditBox }
        input.holdKey { it.keyUp }
        ticks(2)
        val walked = client { it.options.keyUp.isDown }
        input.releaseKey { it.keyUp }
        check(!walked) { "typing in the recipe book moved the player" }
    }
})

private fun GameTestScope.bindForward(key: String) = client {
    it.options.keyUp.setKey(InputConstants.getKey(key))
    KeyMapping.resetMapping()
}

private fun GameTestScope.clickRecipeBook(find: (GuiEventListener) -> AbstractWidget?) {
    val (x, y) = client { mc ->
        val screen = checkNotNull(mc.gui.screen())
        val book = screen.children().firstNotNullOf { it as? RecipeBookComponent<*> }
        if (!book.isVisible) {
            book.toggleVisibility()
        }
        val widget = book.children().firstNotNullOf(find)
        val window = mc.window
        (widget.x + 5.0) * window.screenWidth / window.guiScaledWidth to
            (widget.y + 5.0) * window.screenHeight / window.guiScaledHeight
    }
    input.setCursorPos(x, y)
    ticks(1)
    input.pressMouse(InputConstants.MOUSE_BUTTON_LEFT)
    ticks(1)
}
