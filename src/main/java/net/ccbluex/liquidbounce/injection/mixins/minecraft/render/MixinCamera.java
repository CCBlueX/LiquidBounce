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
package net.ccbluex.liquidbounce.injection.mixins.minecraft.render;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.sugar.Local;
import net.ccbluex.liquidbounce.event.EventManager;
import net.ccbluex.liquidbounce.event.events.PerspectiveEvent;
import net.ccbluex.liquidbounce.features.module.modules.combat.aimbot.ModuleDroneControl;
import net.ccbluex.liquidbounce.features.module.modules.render.ModuleAspect;
import net.ccbluex.liquidbounce.features.module.modules.render.ModuleFreeCam;
import net.ccbluex.liquidbounce.features.module.modules.render.ModuleFreeLook;
import net.ccbluex.liquidbounce.features.module.modules.render.ModuleNoFov;
import net.ccbluex.liquidbounce.features.module.modules.render.ModuleSmoothCamera;
import net.ccbluex.liquidbounce.features.module.modules.render.ModuleZoom;
import net.ccbluex.liquidbounce.utils.aiming.RotationManager;
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation;
import net.minecraft.client.Camera;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.invoke.arg.Args;

@Mixin(Camera.class)
public abstract class MixinCamera {

    @Shadow
    private boolean detached;

    @Shadow
    protected abstract void setRotation(float yRot, float xRot);

    @Shadow
    protected abstract float getMaxZoom(float maxZoom);

    @Shadow
    protected abstract void move(float zoom, float dy, float dx);

    @Shadow
    public abstract void setPosition(Vec3 pos);

    @Shadow
    public abstract boolean isPanoramicMode();

    @Shadow
    private @Nullable Entity entity;

    @Shadow
    @Final
    private Minecraft minecraft;

    @ModifyExpressionValue(method = "alignWithEntity", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;getViewYRot(F)F"))
    private float useBdsViewYaw(float original) {
        var rotation = RotationManager.INSTANCE.getBdsViewRotation();
        return this.entity == this.minecraft.player && rotation != null ? rotation.yaw() : original;
    }

    @ModifyExpressionValue(method = "alignWithEntity", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;getViewXRot(F)F"))
    private float useBdsViewPitch(float original) {
        var rotation = RotationManager.INSTANCE.getBdsViewRotation();
        return this.entity == this.minecraft.player && rotation != null ? rotation.pitch() : original;
    }

    @Inject(method = "alignWithEntity", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Camera;setPosition(DDD)V", shift = At.Shift.AFTER))
    private void hookFreeCamModifiedPosition(float partialTicks, CallbackInfo ci) {
        ModuleFreeCam.INSTANCE.applyCameraPosition(this.entity, partialTicks);
    }

    @ModifyArgs(method = "alignWithEntity", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Camera;setRotation(FF)V"))
    private void hookFreeCamModifiedRotation(Args args, @Local(argsOnly = true, name = "partialTicks") float partialTicks) {
        if (this.entity == this.minecraft.player && ModuleFreeCam.PositionState.INSTANCE.getAvailable()) {
            final Rotation rot = ModuleFreeCam.PositionState.INSTANCE.interpolateRot(partialTicks);
            args.set(0, rot.yaw());
            args.set(1, rot.pitch());
        }
    }

    @Inject(method = "alignWithEntity", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Camera;setPosition(DDD)V", shift = At.Shift.AFTER), cancellable = true)
    private void modifyCameraOrientation(float partialTicks, CallbackInfo ci) {
        if (ModuleFreeLook.INSTANCE.getRunning()) {
            this.detached = true;

            var cameraYaw = ModuleFreeLook.INSTANCE.getCameraYaw();
            var cameraPitch = ModuleFreeLook.INSTANCE.getCameraPitch();

            if (ModuleFreeLook.INSTANCE.isInvertedView()) {
                setRotation(cameraYaw + 180, -cameraPitch);
            } else {
                setRotation(cameraYaw, cameraPitch);
            }

            float scale = this.entity instanceof LivingEntity livingEntity ? livingEntity.getScale() : 1.0F;
            float desiredCameraDistance = PerspectiveEvent.INSTANCE.getDistance();

            move(-getMaxZoom(desiredCameraDistance * scale), 0.0f, 0.0f);

            ci.cancel();
            return;
        }
        var screen = ModuleDroneControl.INSTANCE.getScreen();

        if (screen != null) {
            this.setPosition(screen.getCameraPos());
            this.setRotation(screen.getCameraRotation().yRot(), screen.getCameraRotation().xRot());
        }
    }

    @Inject(method = "alignWithEntity", at = @At("TAIL"))
    private void applyFreeCamPlayerSelfRendering(float partialTicks, CallbackInfo ci) {
        if (ModuleFreeCam.INSTANCE.getRunning()) {
            this.detached = true;
        }
    }

    @ModifyArg(
        method = "alignWithEntity",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Camera;setPosition(Lnet/minecraft/world/phys/Vec3;)V")
    )
    private Vec3 modifyPositionVehicle(Vec3 original) {
        if (ModuleFreeLook.INSTANCE.getRunning()) {
            return original;
        }

        ModuleSmoothCamera.cameraUpdate(original);
        return ModuleSmoothCamera.shouldApplyChanges() ? ModuleSmoothCamera.INSTANCE.getSmoothPos() : original;
    }

    @ModifyArgs(method = "alignWithEntity", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Camera;setPosition(DDD)V"))
    private void modifyPosition(Args args) {
        if (ModuleFreeLook.INSTANCE.getRunning()) {
            return;
        }

        Vec3 original = new Vec3(args.get(0), args.get(1), args.get(2));
        ModuleSmoothCamera.cameraUpdate(original);
        if (ModuleSmoothCamera.shouldApplyChanges()) {
            Vec3 smoothPos = ModuleSmoothCamera.INSTANCE.getSmoothPos();
            args.set(0, smoothPos.x);
            args.set(1, smoothPos.y);
            args.set(2, smoothPos.z);
        }
    }


    /**
     * <pre>
     *     minecraft.options.fov.get().intValue();
     * </pre>
     */
    @ModifyExpressionValue(method = {
        "createProjectionMatrixForCulling",
        "getFluidInCamera",
        "calculateFov",
    }, at = @At(value = "INVOKE", target = "Ljava/lang/Integer;intValue()I", remap = false))
    private int hookGetFov(int original) {
        int result;

        if (ModuleZoom.INSTANCE.getRunning()) {
            return ModuleZoom.INSTANCE.getFov(true, 0);
        } else {
            result = ModuleZoom.INSTANCE.getFov(false, original);
        }

        if (ModuleNoFov.INSTANCE.getRunning() && result == original) {
            return ModuleNoFov.INSTANCE.getFov(result);
        }

        return result;
    }

    /**
     * <pre>
     *     if (this.isPanoramicMode) {
     *         return 90.0F;
     *     }
     *     ...
     *     return this.modifyFovBasedOnDeathOrFluid(partialTicks, fov);
     * </pre>
     *
     * The base fov above is an {@code int}, so the zoom would end in whole degrees. Re-add the fraction.
     */
    @ModifyReturnValue(method = "calculateFov", at = @At("RETURN"))
    private float smoothZoomFov(float original) {
        // The early return never reads the hooked fov, so its constant fov carries no fraction of ours.
        if (this.isPanoramicMode()) {
            return original;
        }

        return ModuleZoom.INSTANCE.applyFractionalFov(original);
    }

    @ModifyReturnValue(method = "getFov", at = @At("RETURN"))
    private float injectShit(float original) {
        var screen = ModuleDroneControl.INSTANCE.getScreen();

        if (screen != null) {
            return Math.min(120f, original / screen.getZoomFactor());
        }

        return original;
    }

    @ModifyArgs(method = "update", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Camera;setupPerspective(FFFFF)V"))
    private void hookAspectRatio(Args args) {
        if (ModuleAspect.INSTANCE.getRunning()) {
            args.set(3, (float) args.get(3) / ModuleAspect.getRatioMultiplier());
        }
    }

    @ModifyArgs(method = "createProjectionMatrixForCulling", at = @At(value = "INVOKE", target = "Lorg/joml/Matrix4f;perspective(FFFFZ)Lorg/joml/Matrix4f;", remap = false))
    private void hookBasicProjectionMatrix(Args args) {
        if (ModuleAspect.INSTANCE.getRunning()) {
            args.set(1, (float) args.get(1) / ModuleAspect.getRatioMultiplier());
        }
    }

    @Inject(method = "tick", at = @At("HEAD"))
    private void tick(CallbackInfo ci) {
        final PerspectiveEvent event = PerspectiveEvent.INSTANCE;
        event.update(minecraft, entity);

        EventManager.INSTANCE.callEvent(event);
    }

    /**
     * Set as spectator to disable smart culling
     */
    @ModifyExpressionValue(method = "extractRenderState", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;isSpectator()Z"))
    private boolean hookFreeCamDisableSmartCullInBlocks(boolean original) {
        return original || ModuleFreeCam.INSTANCE.getRunning();
    }

    @ModifyExpressionValue(method = "alignWithEntity",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/client/Options;getCameraType()Lnet/minecraft/client/CameraType;"
        )
    )
    private CameraType hookPerspectiveEventOnCamera(CameraType original) {
        return PerspectiveEvent.INSTANCE.getPerspective();
    }

    @ModifyConstant(method = "getMaxZoom", constant = @Constant(intValue = 8))
    private int hookCameraClip(int constant) {
        return (PerspectiveEvent.INSTANCE.getNoClip()) ? 0 : constant;
    }

    @ModifyExpressionValue(method = "alignWithEntity", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Camera;getMaxZoom(F)F"))
    private float hookCameraDistance(float original, float partialTicks) {
        if (!PerspectiveEvent.INSTANCE.getNoClip()) {
            return original;
        }

        final float lastDistance = PerspectiveEvent.INSTANCE.getLastDistance();
        final float distance = PerspectiveEvent.INSTANCE.getDistance();
        return distance != lastDistance ? Mth.lerp(partialTicks, lastDistance, distance) : distance;
    }

}
