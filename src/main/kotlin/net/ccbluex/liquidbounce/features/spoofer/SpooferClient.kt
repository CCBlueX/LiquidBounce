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
package net.ccbluex.liquidbounce.features.spoofer

import net.ccbluex.liquidbounce.config.types.group.Mode
import net.ccbluex.liquidbounce.config.types.group.ModeValueGroup
import net.ccbluex.liquidbounce.config.types.group.ToggleableValueGroup
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket
import net.minecraft.network.protocol.common.custom.BrandPayload
import net.minecraft.server.packs.repository.KnownPack

@Suppress("SpellCheckingInspection")
object SpooferClient : ToggleableValueGroup(name = "ClientSpoofer", enabled = false) {

    val mode = modes(
        this,
        "Mode",
        Lunar,
        arrayOf(Vanilla, Geyser, Lunar, Cheatbreaker, Custom)
    )

    override val running: Boolean
        get() = this.enabled

    private val isVanillaSpoofing: Boolean
        get() = running && mode.activeMode == Vanilla

    fun clientBrand(brand: String) = if (running) mode.activeMode.getBrand() else brand

    fun filterKnownPacks(knownPacks: List<KnownPack>): List<KnownPack> =
        if (isVanillaSpoofing) knownPacks.filter(KnownPack::isVanilla) else knownPacks

    fun shouldDropOutgoingPacket(packet: Packet<*>): Boolean =
        isVanillaSpoofing &&
            packet is ServerboundCustomPayloadPacket &&
            packet.payload.type().id != BrandPayload.TYPE.id

    private object Vanilla : SpoofMode("Vanilla") {
        override fun getBrand(): String = "vanilla"
    }

    private object Geyser : SpoofMode("Geyser") {
        override fun getBrand(): String = "geyser"
    }

    private object Lunar : SpoofMode("Lunar") {
        override fun getBrand(): String = "lunarclient:v2.21.33-2612"
    }

    private object Cheatbreaker : SpoofMode("Cheatbreaker") {
        override fun getBrand(): String = "CB"
    }

    private object Custom : SpoofMode("Custom") {

        val brandName by text("BrandName", "")

        override fun getBrand(): String = brandName

    }

    abstract class SpoofMode(name: String) : Mode(name) {

        override val parent: ModeValueGroup<*>
            get() = mode

        abstract fun getBrand(): String

    }

}
