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
package net.ccbluex.liquidbounce.injection.mixins.minecraft.network;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.ccbluex.liquidbounce.features.spoofer.SpooferClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl;
import net.minecraft.client.multiplayer.ClientConfigurationPacketListenerImpl;
import net.minecraft.client.multiplayer.CommonListenerCookie;
import net.minecraft.network.Connection;
import net.minecraft.server.packs.repository.KnownPack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;

@Mixin(ClientConfigurationPacketListenerImpl.class)
public abstract class MixinClientConfigurationPacketListenerImpl extends ClientCommonPacketListenerImpl {

    protected MixinClientConfigurationPacketListenerImpl(
        Minecraft minecraft,
        Connection connection,
        CommonListenerCookie cookie
    ) {
        super(minecraft, connection, cookie);
    }

    @ModifyExpressionValue(
        method = "handleSelectKnownPacks",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/network/protocol/configuration/ClientboundSelectKnownPacks;knownPacks()Ljava/util/List;"
        )
    )
    private List<KnownPack> filterKnownPacks(List<KnownPack> original) {
        if (this.connection.isMemoryConnection()) {
            return original;
        }
        return SpooferClient.INSTANCE.filterKnownPacks(original);
    }

}
