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
package net.ccbluex.liquidbounce.utils.aiming

import net.ccbluex.liquidbounce.event.events.PacketEvent
import net.ccbluex.liquidbounce.event.events.TransferOrigin
import net.ccbluex.liquidbounce.features.blink.BlinkManager
import net.ccbluex.liquidbounce.features.module.modules.combat.backtrack.ModuleBacktrack
import net.ccbluex.liquidbounce.features.module.modules.movement.ModuleFreeze
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.client.network
import net.ccbluex.liquidbounce.utils.client.player
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket
import net.minecraft.network.protocol.game.ClientboundPlayerRotationPacket
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket
import net.minecraft.network.protocol.game.ServerboundUseItemPacket
import net.minecraft.util.Mth
import net.minecraft.world.entity.Relative

internal class ServerRotationTracker {

    var actualServerRotation = Rotation.ZERO
        private set

    private var theoreticalServerRotation = Rotation.ZERO

    private val isDelayed
        get() = BlinkManager.isLagging || ModuleBacktrack.isLagging() || ModuleFreeze.running

    val serverRotation: Rotation
        get() = if (isDelayed) theoreticalServerRotation else actualServerRotation

    fun reset() {
        actualServerRotation = Rotation.ZERO
        theoreticalServerRotation = Rotation.ZERO
    }

    fun onPacket(event: PacketEvent) {
        val rotation = when (val packet = event.packet) {
            is ServerboundMovePlayerPacket -> {
                if (!packet.hasRot) {
                    return
                }
                serverboundRotation(packet.yRot, packet.xRot)
            }
            is ClientboundPlayerPositionPacket -> clientboundRotation(
                packet.change.yRot,
                packet.change.xRot,
                Relative.Y_ROT in packet.relatives,
                Relative.X_ROT in packet.relatives,
            )
            is ClientboundPlayerRotationPacket -> clientboundRotation(
                packet.yRot,
                packet.xRot,
                packet.relativeY,
                packet.relativeX,
            )
            is ServerboundUseItemPacket -> serverboundRotation(packet.yRot, packet.xRot)
            else -> return
        }

        if (event.origin == TransferOrigin.INCOMING || !event.isCancelled) {
            actualServerRotation = rotation
        }
        theoreticalServerRotation = rotation
    }

    fun sendRotationIfChanged(rotation: Rotation): Boolean {
        if (serverboundRotation(rotation.yaw, rotation.pitch) == serverRotation) {
            return false
        }

        sendRotationPacket(rotation)
        return true
    }

    private fun serverboundRotation(yaw: Float, pitch: Float) = Rotation(
        yaw = Mth.wrapDegrees(yaw),
        pitch = Mth.wrapDegrees(pitch).coerceIn(-90f, 90f),
        isNormalized = true,
    )

    private fun clientboundRotation(
        yaw: Float,
        pitch: Float,
        relativeYaw: Boolean,
        relativePitch: Boolean,
    ) = Rotation(
        yaw = yaw + if (relativeYaw) actualServerRotation.yaw else 0f,
        pitch = (pitch + if (relativePitch) actualServerRotation.pitch else 0f).coerceIn(-90f, 90f),
        isNormalized = true,
    )

}

internal fun sendRotationPacket(rotation: Rotation) {
    network.send(
        ServerboundMovePlayerPacket.Rot(
            rotation.yaw,
            rotation.pitch,
            player.onGround(),
            player.horizontalCollision,
        )
    )
}
