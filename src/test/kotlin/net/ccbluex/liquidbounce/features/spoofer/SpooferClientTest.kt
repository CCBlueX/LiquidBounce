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

import net.ccbluex.liquidbounce.test.MinecraftBootstrap
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket
import net.minecraft.network.protocol.common.custom.BrandPayload
import net.minecraft.network.protocol.common.custom.DiscardedPayload
import net.minecraft.resources.Identifier
import net.minecraft.server.packs.repository.KnownPack
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeAll
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SpooferClientTest {

    companion object {
        @JvmStatic
        @BeforeAll
        fun bootstrap() {
            MinecraftBootstrap.ensureInitialized()
        }
    }

    @AfterEach
    fun tearDown() {
        SpooferClient.enabled = false
        SpooferClient.mode.setByString("Lunar")
    }

    @Test
    fun `vanilla mode strips non-vanilla known packs and drops fabric channels`() {
        SpooferClient.enabled = true
        SpooferClient.mode.setByString("Vanilla")

        val vanillaPack = KnownPack("minecraft", "core", "26.3")
        val modPack = KnownPack("fabric", "fabric-api", "0.165.0")
        assertEquals(listOf(vanillaPack), SpooferClient.filterKnownPacks(listOf(vanillaPack, modPack)))

        assertFalse(SpooferClient.shouldDropOutgoingPacket(ServerboundCustomPayloadPacket(BrandPayload("vanilla"))))

        val blockedIds = listOf(
            "minecraft:register",
            "minecraft:unregister",
            "c:register",
            "c:version",
            "fabric:registry/sync",
            "servux:structures"
        )
        for (channel in blockedIds) {
            val packet = ServerboundCustomPayloadPacket(DiscardedPayload(Identifier.parse(channel)))
            assertTrue(SpooferClient.shouldDropOutgoingPacket(packet))
        }
    }

    @Test
    fun `disabled or non-vanilla modes leave known packs and channels untouched`() {
        val vanillaPack = KnownPack("minecraft", "core", "26.3")
        val modPack = KnownPack("fabric", "fabric-api", "0.165.0")
        val packs = listOf(vanillaPack, modPack)
        val registerPacket = ServerboundCustomPayloadPacket(DiscardedPayload(Identifier.parse("c:register")))

        SpooferClient.enabled = false
        SpooferClient.mode.setByString("Vanilla")
        assertEquals(packs, SpooferClient.filterKnownPacks(packs))
        assertFalse(SpooferClient.shouldDropOutgoingPacket(registerPacket))

        SpooferClient.enabled = true
        SpooferClient.mode.setByString("Lunar")
        assertEquals(packs, SpooferClient.filterKnownPacks(packs))
        assertFalse(SpooferClient.shouldDropOutgoingPacket(registerPacket))
    }

}
