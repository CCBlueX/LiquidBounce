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
package net.ccbluex.liquidbounce.utils.inventory

import com.mojang.blaze3d.platform.InputConstants
import net.ccbluex.liquidbounce.utils.client.mc
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.render.GuiRenderer
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.client.renderer.RenderPipelines
import net.minecraft.core.component.DataComponents
import net.minecraft.network.chat.Component
import net.minecraft.resources.Identifier
import net.minecraft.world.item.ItemStack

/**
 * Read-only container preview screen for peeking inside held container items
 * (such as shulker boxes or bundles) without sending container packets.
 */
class PeekContainerScreen(
    title: Component,
    private val items: List<ItemStack>,
    private val rows: Int,
    private val parent: Screen? = null,
) : Screen(title) {

    private val backgroundHeight = HEADER_HEIGHT + rows * SLOT_SIZE + BOTTOM_BORDER_HEIGHT
    private var leftPos = 0
    private var topPos = 0

    override fun init() {
        leftPos = (width - BACKGROUND_WIDTH) / 2
        topPos = (height - backgroundHeight) / 2
    }

    override fun extractRenderState(context: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) {
        super.extractRenderState(context, mouseX, mouseY, delta)

        context.text(font, title, leftPos + TITLE_X, topPos + TITLE_Y, TITLE_COLOR, false)

        val hoveredIndex = slotAt(mouseX.toDouble(), mouseY.toDouble())
        val totalSlots = rows * COLUMNS

        for (index in 0 until totalSlots) {
            val col = index % COLUMNS
            val row = index / COLUMNS
            val slotX = leftPos + SLOT_START_X + col * SLOT_SIZE
            val slotY = topPos + SLOT_START_Y + row * SLOT_SIZE
            val stack = items.getOrElse(index) { ItemStack.EMPTY }

            if (!stack.isEmpty) {
                val seed = slotX + slotY * BACKGROUND_WIDTH
                context.item(stack, slotX, slotY, seed)
                context.itemDecorations(font, stack, slotX, slotY, null)
            }

            if (index == hoveredIndex) {
                context.fillGradient(
                    slotX,
                    slotY,
                    slotX + GuiRenderer.DEFAULT_ITEM_SIZE,
                    slotY + GuiRenderer.DEFAULT_ITEM_SIZE,
                    SLOT_HIGHLIGHT_COLOR,
                    SLOT_HIGHLIGHT_COLOR,
                )
            }
        }

        val hoveredStack = hoveredIndex?.let { items.getOrNull(it) } ?: ItemStack.EMPTY
        if (!hoveredStack.isEmpty) {
            context.setTooltipForNextFrame(
                font,
                getTooltipFromItem(mc, hoveredStack),
                hoveredStack.tooltipImage,
                mouseX,
                mouseY,
            )
        }
    }

    override fun extractBackground(context: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) {
        extractTransparentBackground(context)
        val topSectionHeight = HEADER_HEIGHT + rows * SLOT_SIZE
        context.blit(
            RenderPipelines.GUI_TEXTURED,
            CONTAINER_BACKGROUND,
            leftPos,
            topPos,
            0.0F,
            0.0F,
            BACKGROUND_WIDTH,
            topSectionHeight,
            TEXTURE_SIZE,
            TEXTURE_SIZE,
        )
        context.blit(
            RenderPipelines.GUI_TEXTURED,
            CONTAINER_BACKGROUND,
            leftPos,
            topPos + topSectionHeight,
            0.0F,
            BOTTOM_BORDER_V,
            BACKGROUND_WIDTH,
            BOTTOM_BORDER_HEIGHT,
            TEXTURE_SIZE,
            TEXTURE_SIZE,
        )
    }

    override fun mouseClicked(event: MouseButtonEvent, doubled: Boolean): Boolean {
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            val index = slotAt(event.x(), event.y())
            val stack = index?.let { items.getOrNull(it) } ?: ItemStack.EMPTY
            if (!stack.isEmpty) {
                val nested = fromItemStack(stack, parent = this)
                if (nested != null) {
                    mc.gui.setScreen(nested)
                    return true
                }
            }
        }
        return super.mouseClicked(event, doubled)
    }

    override fun keyPressed(input: KeyEvent): Boolean {
        if (mc.options.keyInventory.matches(input)) {
            mc.gui.setScreen(null)
            return true
        }
        return super.keyPressed(input)
    }

    override fun onClose() {
        mc.gui.setScreen(parent)
    }

    override fun isPauseScreen() = false

    private fun slotAt(mouseX: Double, mouseY: Double): Int? {
        val relX = mouseX - leftPos - SLOT_START_X
        val relY = mouseY - topPos - SLOT_START_Y
        if (relX < 0.0 || relY < 0.0) {
            return null
        }

        val col = (relX / SLOT_SIZE).toInt()
        val row = (relY / SLOT_SIZE).toInt()
        if (col >= COLUMNS || row >= rows) {
            return null
        }

        return row * COLUMNS + col
    }

    companion object {
        private val CONTAINER_BACKGROUND = Identifier.withDefaultNamespace("textures/gui/container/generic_54.png")

        private const val TEXTURE_SIZE = 256
        private const val BACKGROUND_WIDTH = 176
        private const val HEADER_HEIGHT = 17
        private const val SLOT_SIZE = 18
        private const val BOTTOM_BORDER_HEIGHT = 7
        private const val BOTTOM_BORDER_V = 215.0F
        private const val COLUMNS = 9
        private const val SHULKER_ROWS = 3
        private const val MAX_ROWS = 6
        private const val SLOT_START_X = 8
        private const val SLOT_START_Y = 18
        private const val TITLE_X = 8
        private const val TITLE_Y = 6
        private const val TITLE_COLOR = -12566464
        private const val SLOT_HIGHLIGHT_COLOR = -2130706433

        /**
         * Creates a [PeekContainerScreen] for [stack] if it holds container or bundle contents.
         */
        fun fromItemStack(stack: ItemStack, parent: Screen? = null): PeekContainerScreen? {
            if (stack.isEmpty) {
                return null
            }

            val container = stack[DataComponents.CONTAINER]
            if (container != null) {
                val copies = container.itemCopies().toList()
                val rows = maxOf(SHULKER_ROWS, (copies.size + COLUMNS - 1) / COLUMNS).coerceAtMost(MAX_ROWS)
                return PeekContainerScreen(stack.hoverName, copies, rows, parent)
            }

            val bundle = stack[DataComponents.BUNDLE_CONTENTS]
            if (bundle != null) {
                val copies = bundle.itemCopies().toList()
                val rows = maxOf(1, (copies.size + COLUMNS - 1) / COLUMNS).coerceAtMost(MAX_ROWS)
                return PeekContainerScreen(stack.hoverName, copies, rows, parent)
            }

            return null
        }
    }

}
