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

package net.ccbluex.liquidbounce.injection.mixins.minecraft.client.renderer;

import com.mojang.blaze3d.pipeline.PipelineCache;
import net.ccbluex.liquidbounce.render.ClientRenderPipelines;
import net.minecraft.client.renderer.pipeline.RenderPipelines;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;
import java.util.List;

@Mixin(RenderPipelines.class)
public abstract class MixinRenderPipelines {

    @Inject(method = "staticPipelinesToPrecompile", at = @At("RETURN"), cancellable = true)
    private static void appendLiquidBouncePipelines(CallbackInfoReturnable<List<PipelineCache.Key>> cir) {
        List<PipelineCache.Key> pipelines = new ArrayList<>(cir.getReturnValue());
        pipelines.addAll(ClientRenderPipelines.pipelinesToPrecompile());
        cir.setReturnValue(pipelines);
    }
}
