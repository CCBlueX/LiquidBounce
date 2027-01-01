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

package net.ccbluex.liquidbounce.injection.mixins.minecraft.client;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.MacosUtil;
import net.ccbluex.liquidbounce.additions.MouseHandlerAddition;
import net.ccbluex.liquidbounce.event.EventManager;
import net.ccbluex.liquidbounce.event.events.*;
import net.ccbluex.liquidbounce.features.module.modules.render.ModuleZoom;
import net.ccbluex.liquidbounce.integration.screen.ScreenManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.BitSet;

@Mixin(MouseHandler.class)
public abstract class MixinMouseHandler implements MouseHandlerAddition {

    @Shadow
    @Final
    private Minecraft minecraft;

    @Shadow
    private double xpos;

    @Shadow
    private double ypos;

    @Unique
    @Override
    public void liquidbounce$setPosition(double x, double y) {
        this.xpos = x;
        this.ypos = y;
        InputConstants.releaseMouse(this.minecraft.getWindow(), this.xpos, this.ypos);
    }

    @Unique
    @Override
    public double liquidbounce$xpos() {
        return this.xpos;
    }

    @Unique
    @Override
    public double liquidbounce$ypos() {
        return this.ypos;
    }

    @Unique
    private final BitSet liquidbounce$pressedButtons = new BitSet();

    @Unique
    @Override
    public boolean liquidbounce$isMouseButtonPressed(int button) {
        return this.liquidbounce$pressedButtons.get(button);
    }

    /**
     * Vanilla only tracks the buttons that are currently held while no screen is open, which is not
     * enough for screens that react to a held button. The state is kept in sync for every button event.
     */
    @Inject(method = "onButton", at = @At("HEAD"))
    private void hookMouseButtonState(long handle, MouseButtonInfo input, int action, CallbackInfo ci) {
        if (handle == 0L || handle != this.minecraft.getWindow().handle()) {
            return;
        }

        if (action == InputConstants.PRESS) {
            this.liquidbounce$pressedButtons.set(input.button());
        } else {
            this.liquidbounce$pressedButtons.clear(input.button());
        }
    }

    /**
     * Hook mouse button event
     */
    @Inject(method = "onButton", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/Gui;overlay()Lnet/minecraft/client/gui/screens/Overlay;", shift = At.Shift.BEFORE, ordinal = 0))
    private void hookMouseButton(long window, MouseButtonInfo input, int action, CallbackInfo ci) {
        final var button = input.button();
        EventManager.INSTANCE.callEvent(new MouseButtonEvent(
                InputConstants.Type.MOUSE.getOrCreate(button),
                button,
                action,
                input.modifiers(),
                this.minecraft.gui.screen()
        ));
    }

    /**
     * Hook mouse scroll event
     */
    @Inject(method = "onScroll", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/Gui;overlay()Lnet/minecraft/client/gui/screens/Overlay;", shift = At.Shift.BEFORE, ordinal = 0), cancellable = true)
    private void hookMouseScroll(long window, double horizontal, double vertical, CallbackInfo callbackInfo) {
        final var event = MacosUtil.IS_MACOS && vertical == 0.0 && this.minecraft.hasShiftDown()
                ? new MouseScrollEvent(0.0, -horizontal)
                : new MouseScrollEvent(horizontal, vertical);
        if (EventManager.INSTANCE.callEvent(event).isCancelled()) {
            callbackInfo.cancel();
        }
    }

    @ModifyExpressionValue(method = "onInputTypeChanged", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/InputType;isKeyboard()Z"))
    private boolean keepCursorOnClientScreens(boolean original) {
        return original && !ScreenManager.isClientScreen(this.minecraft.gui.screen());
    }

    @Inject(method = "onScroll", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;isSpectator()Z", shift = At.Shift.BEFORE), cancellable = true)
    private void hookMouseScroll(long window, double horizontal, double vertical, CallbackInfo ci, @Local(name = "wheel") int i) {
        if (EventManager.INSTANCE.callEvent(new MouseScrollInHotbarEvent(i)).isCancelled()) {
            ci.cancel();
        }
    }

    /**
     * Hook mouse cursor event
     */
    @Inject(method = "onMove", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;isWindowActive()Z", shift = At.Shift.BEFORE, ordinal = 0))
    private void hookCursorPos(long handle, double xpos, double ypos, double xrel, double yrel, CallbackInfo ci) {
        EventManager.INSTANCE.callEvent(new MouseCursorEvent(xpos, ypos));
    }

    @ModifyExpressionValue(method = "turnPlayer", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/CameraType;isFirstPerson()Z"))
    private boolean injectZoomCondition1(boolean original) {
        return original || ModuleZoom.INSTANCE.getRunning();
    }

    @ModifyExpressionValue(method = "turnPlayer", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;isScoping()Z"))
    private boolean injectZoomCondition2(boolean original) {
        return original || ModuleZoom.INSTANCE.getRunning();
    }

    @WrapOperation(method = "turnPlayer", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;turn(DD)V"), require = 1, allow = 1)
    private void modifyMouseRotationInput(LocalPlayer instance, double cursorDeltaX, double cursorDeltaY, Operation<Void> original) {
        final MouseRotationEvent event = new MouseRotationEvent(cursorDeltaX, cursorDeltaY);
        EventManager.INSTANCE.callEvent(event);

        if (!event.isCancelled()) {
            original.call(instance, event.getCursorDeltaX(), event.getCursorDeltaY());
        }
    }

}
