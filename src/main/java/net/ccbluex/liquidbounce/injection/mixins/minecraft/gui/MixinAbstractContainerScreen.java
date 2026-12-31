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

package net.ccbluex.liquidbounce.injection.mixins.minecraft.gui;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.mojang.blaze3d.platform.InputConstants;
import net.ccbluex.liquidbounce.features.module.modules.misc.ModuleItemScroller;
import net.ccbluex.liquidbounce.features.module.modules.movement.inventorymove.ModuleInventoryMove;
import net.ccbluex.liquidbounce.features.module.modules.player.cheststealer.features.FeatureSilentScreen;
import net.ccbluex.liquidbounce.features.module.modules.render.ModuleBetterInventory;
import net.ccbluex.liquidbounce.injection.mixins.minecraft.client.MixinMouseHandlerAccessor;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.inventory.SlotWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.util.Util;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(AbstractContainerScreen.class)
public abstract class MixinAbstractContainerScreen<T extends AbstractContainerMenu> extends MixinScreen {

    @Shadow
    @Final
    protected T menu;

    @Shadow
    @Nullable
    protected abstract SlotWidget getHoveredSlot();

    @Shadow
    private ItemStack lastQuickMoved;

    @Shadow
    protected abstract void slotClicked(SlotWidget slotWidget, int id, int button, ContainerInput actionType);

    @Shadow
    private boolean skipNextRelease;

    @Shadow
    private @Nullable SlotWidget lastClickSlotWidget;

    @Inject(method = "slotClicked(Lnet/minecraft/client/gui/components/inventory/SlotWidget;IILnet/minecraft/world/inventory/ContainerInput;)V", at = @At("HEAD"), cancellable = true)
    private void cancelMouseClick(SlotWidget slotWidget, int slotId, int button, ContainerInput actionType, CallbackInfo ci) {
        if (FeatureSilentScreen.INSTANCE.getShouldHide()) {
            ci.cancel();
        }
    }

    @Inject(method = "extractContents", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/screens/inventory/AbstractContainerScreen;extractSlots(Lnet/minecraft/client/gui/GuiGraphicsExtractor;)V", shift = At.Shift.AFTER))
    private void hookDrawSlot(GuiGraphicsExtractor context, CallbackInfo ci) {
        var mouseX = context.mouseX();
        var mouseY = context.mouseY();
        var cursorStack = this.menu.getCarried();
        var slotWidget = getHoveredSlot();

        if (!cursorStack.isEmpty() || slotWidget == null) {
            return;
        }

        var stack = slotWidget.slot().getItem();
        if (!ModuleBetterInventory.INSTANCE.drawContainerItemView(context, cursorStack, mouseX, mouseY)) {
            ModuleBetterInventory.INSTANCE.drawContainerItemView(context, stack, mouseX, mouseY);
        }

        if (matchingItemScrollerMoveConditions()) {
            this.lastQuickMoved = stack.isEmpty() ? ItemStack.EMPTY : stack.copy();

            ModuleItemScroller.getClickMode().getAction().invoke(this.menu, slotWidget, this::slotClicked);

            this.skipNextRelease = true;

            this.lastClickSlotWidget = slotWidget;
            // See Mouse.onMouseButton
            /*
            <pre>
             long l = Util.getMeasuringTimeMs();
             boolean bl2 = this.lastMouseClick != null
             && l - this.lastMouseClick.time() < 250L
             && this.lastMouseClick.screen() == screen
             && this.lastMouseButton == click.button();
             if (screen.mouseClicked(click, bl2)) {
             this.lastMouseClick = new Mouse.MouseClickTime(l, screen);
             this.lastMouseButton = mouseInput.button();
             return;
             }
             </pre>
             */
            var mouse = (MixinMouseHandlerAccessor) this.minecraft.mouseHandler;
            mouse.setLastClick(new MouseHandler.LastClick(Util.getMillis(), (Screen) (Object) this));
            mouse.setLastClickButton(InputConstants.MOUSE_BUTTON_LEFT);

            ModuleItemScroller.INSTANCE.resetChronometer();
        }
    }

    @ModifyExpressionValue(method = {"keyPressed", "keyReleased"}, at = @At(value = "INVOKE", target = "Lnet/minecraft/client/input/KeyEvent;isSelection()Z"))
    private boolean keepMovementKeysOffSlots(boolean original, KeyEvent event) {
        return original && !ModuleInventoryMove.shouldHandleInputs(event);
    }

    @Inject(method = "mouseClicked", at = @At("HEAD"), cancellable = true)
    private void hookMouseClicked(MouseButtonEvent click, boolean doubled, CallbackInfoReturnable<Boolean> cir) {
        /*
         * We move the item by itself, we don't need this action by Minecraft
         */
        if (matchingItemScrollerMoveConditions()) {
            cir.cancel();
        }
    }

    @Unique
    private boolean matchingItemScrollerMoveConditions() {
        return getHoveredSlot() != null && ModuleItemScroller.INSTANCE.canPerformScroll();
    }

}
