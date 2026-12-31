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
package net.ccbluex.liquidbounce.utils.client

import com.viaversion.viafabricplus.ViaFabricPlus
import net.ccbluex.liquidbounce.utils.client.vfp.VfpCompatibility
import net.ccbluex.liquidbounce.utils.client.vfp.VfpCompatibility1_8
import net.minecraft.SharedConstants
import net.minecraft.core.BlockPos
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket

// Only runs once
val usesViaFabricPlus = runCatching {
    Class.forName("com.viaversion.viafabricplus.ViaFabricPlus")

    // Register ViaFabricPlus protocol version change callback
    ViaFabricPlus.api().addChangeProtocolVersionListener { _, _ ->
        // Update the window title
        mc.execute {
            mc.updateTitle()
        }
    }

    true
}.getOrDefault(false)

/**
 * Both 1.20.3 and 1.20.4 use protocol 765, so we can use this as a default
 */
val defaultProtocolVersion = ClientProtocolVersion(
    SharedConstants.getCurrentVersion().name(),
    SharedConstants.getCurrentVersion().protocolVersion()
)

val protocolVersion: ClientProtocolVersion
    get() = runCatching {
        // Check if the ViaFabricPlus mod is loaded - prevents from causing too many exceptions
        if (usesViaFabricPlus) {
            return@runCatching VfpCompatibility.INSTANCE.unsafeGetProtocolVersion()!!
        } else {
            return@runCatching defaultProtocolVersion
        }
    }.onFailure {
        logger.error("Failed to get protocol version", it)
    }.getOrDefault(defaultProtocolVersion)

val protocolVersions: Array<ClientProtocolVersion>
    get() = runCatching {
        // Check if the ViaFabricPlus mod is loaded - prevents from causing too many exceptions
        if (usesViaFabricPlus) {
            return@runCatching VfpCompatibility.INSTANCE.unsafeGetProtocolVersions()
        } else {
            return@runCatching arrayOf(defaultProtocolVersion)
        }
    }.onFailure {
        logger.error("Failed to get protocol version", it)
    }.getOrDefault(arrayOf(defaultProtocolVersion))

@JvmRecord
data class ClientProtocolVersion(val name: String, val version: Int)

val isEqual1_8: Boolean
    get() = runCatching {
        // Check if the ViaFabricPlus mod is loaded - prevents from causing too many exceptions
        usesViaFabricPlus && VfpCompatibility.INSTANCE.isEqual1_8
    }.onFailure {
        logger.error("Failed to check if the server is using old combat", it)
    }.getOrDefault(false)

val isBlocksAttacksExisting: Boolean
    get() = isOlderThanOrEqual1_8 || isNewerThanOrEquals1_21_5

val isOlderThanOrEqual1_8: Boolean
    get() = runCatching {
        // Check if the ViaFabricPlus mod is loaded - prevents from causing too many exceptions
        usesViaFabricPlus && VfpCompatibility.INSTANCE.isOlderThanOrEqual1_8
    }.onFailure {
        logger.error("Failed to check if the server is using old combat", it)
    }.getOrDefault(false)

val isOlderThanOrEquals1_7_10: Boolean
    get() = runCatching {
        // Check if the ViaFabricPlus mod is loaded - prevents from causing too many exceptions
        usesViaFabricPlus && VfpCompatibility.INSTANCE.isOlderThanOrEqual1_7_10
    }.onFailure {
        logger.error("Failed to check if the server is using 1.7.10-", it)
    }.getOrDefault(false)

val isNewerThanOrEquals1_16: Boolean
    get() = runCatching {
        // Check if the ViaFabricPlus mod is loaded - prevents from causing too many exceptions
        usesViaFabricPlus && VfpCompatibility.INSTANCE.isNewerThanOrEqual1_16
    }.onFailure {
        logger.error("Failed to check if the server is using 1.16+", it)
    }.getOrDefault(true)

/**
 * Offhand cannot be used as a SWAP target in any container on 1.15.2 and below.
 *
 * https://github.com/ViaVersion/ViaFabricPlus/blob/8f96c699edc97db8a3fc58c1533e8cf41dd46aaf/src/main/java/com/viaversion/viafabricplus/injection/mixin/features/v1_15_2/MixinMultiPlayerGameMode.java#L67
 */
val isOlderThanOrEqual1_15_2: Boolean
    get() = runCatching {
        // Check if the ViaFabricPlus mod is loaded - prevents from causing too many exceptions
        usesViaFabricPlus && VfpCompatibility.INSTANCE.isOlderThanOrEqual1_15_2
    }.onFailure {
        logger.error("Failed to check if the server is using 1.15.2", it)
    }.getOrDefault(false)

val isOlderThanOrEqual1_13_2: Boolean
    get() = runCatching {
        // Check if the ViaFabricPlus mod is loaded - prevents from causing too many exceptions
        usesViaFabricPlus && VfpCompatibility.INSTANCE.isOlderThanOrEqual1_13_2
    }.onFailure {
        logger.error("Failed to check if the server is using 1.13.2", it)
    }.getOrDefault(false)

val isOlderThanOrEqual1_12_2: Boolean
    get() = runCatching {
        // Check if the ViaFabricPlus mod is loaded - prevents from causing too many exceptions
        usesViaFabricPlus && VfpCompatibility.INSTANCE.isOlderThanOrEqual1_12_2
    }.onFailure {
        logger.error("Failed to check if the server is using 1.12.2", it)
    }.getOrDefault(false)

val isOlderThan1_20_5: Boolean
    get() = runCatching {
        usesViaFabricPlus && VfpCompatibility.INSTANCE.isOlderThan1_20_5
    }.onFailure {
        logger.error("Failed to check if the server is using a pre-1.20.5 protocol", it)
    }.getOrDefault(false)

val isOlderThan1_19_4: Boolean
    get() = runCatching {
        usesViaFabricPlus && VfpCompatibility.INSTANCE.isOlderThan1_19_4
    }.onFailure {
        logger.error("Failed to check if the server is using a pre-1.19.4 protocol", it)
    }.getOrDefault(false)

val isOlderThan1_20_2: Boolean
    get() = runCatching {
        // Check if the ViaFabricPlus mod is loaded - prevents from causing too many exceptions
        usesViaFabricPlus && VfpCompatibility.INSTANCE.isOlderThan1_20_2
    }.onFailure {
        logger.error("Failed to check if the server is using 1.20.2", it)
    }.getOrDefault(false)

/**
 * 1.21 added rotation fields to [net.minecraft.network.protocol.game.ServerboundUseItemPacket].
 * Older protocols need the movement rotation packet to be sent before a use-item interaction.
 */
val isOlderThan1_21: Boolean
    get() = runCatching {
        usesViaFabricPlus && VfpCompatibility.INSTANCE.isOlderThan1_21
    }.onFailure {
        logger.error("Failed to check if the server is using a pre-1.21 protocol", it)
    }.getOrDefault(false)

/**
 * Since 1.21.2 falling on slime block while sneaking won't cause damage.
 * (Yes this is a bug, not feature)
 */
val isOlderThan1_21_2: Boolean
    get() = runCatching {
        // Check if the ViaFabricPlus mod is loaded - prevents from causing too many exceptions
        usesViaFabricPlus && VfpCompatibility.INSTANCE.isOlderThan1_21_2
    }.onFailure {
        logger.error("Failed to check if the server is using 1.21.2(3)", it)
    }.getOrDefault(false)

/**
 * 1.21.4 client + 1.8 server can block with sword,
 * but the [net.minecraft.world.item.ItemStack] has no
 * [net.minecraft.core.component.DataComponents.BLOCKS_ATTACKS]
 */
val isEqual1_21_4: Boolean
    get() = runCatching {
        // Check if the ViaFabricPlus mod is loaded - prevents from causing too many exceptions
        usesViaFabricPlus && VfpCompatibility.INSTANCE.isEqual1_21_4
    }.onFailure {
        logger.error("Failed to check if the server is using 1.21.4", it)
    }.getOrDefault(false)

/**
 * Since 1.21.5 anything can be used to blocking
 */
val isNewerThanOrEquals1_21_5: Boolean
    get() = runCatching {
        // Check if the ViaFabricPlus mod is loaded - prevents from causing too many exceptions
        usesViaFabricPlus && VfpCompatibility.INSTANCE.isNewerThanOrEqual1_21_5
    }.onFailure {
        logger.error("Failed to check if the server is using 1.21.5+", it)
    }.getOrDefault(true)

/**
 * Since 1.21.6 the [ServerboundPlayerCommandPacket.Action] removed 2 entries for sneaking
 */
val isNewerThanOrEquals1_21_6: Boolean
    get() = runCatching {
        // Check if the ViaFabricPlus mod is loaded - prevents from causing too many exceptions
        usesViaFabricPlus && VfpCompatibility.INSTANCE.isNewerThanOrEqual1_21_6
    }.onFailure {
        logger.error("Failed to check if the server is using 1.21.6+", it)
    }.getOrDefault(true)

/**
 * Since 1.21.9 the byte format of [net.minecraft.world.phys.Vec3] have been rewritten
 * with [net.minecraft.network.LpVec3].
 */
val isNewerThanOrEquals1_21_9: Boolean
    get() = runCatching {
        // Check if the ViaFabricPlus mod is loaded - prevents from causing too many exceptions
        usesViaFabricPlus && VfpCompatibility.INSTANCE.isNewerThanOrEqual1_21_9
    }.onFailure {
        logger.error("Failed to check if the server is using 1.21.9+", it)
    }.getOrDefault(true)

/**
 * Since 26.1 [net.minecraft.network.protocol.game.ServerboundInteractPacket] has only one mode
 * with entity and relative position (previous `INTERACT_AT`).
 */
val isOlderThanOrEquals1_21_11: Boolean
    get() = runCatching {
        // Check if the ViaFabricPlus mod is loaded - prevents from causing too many exceptions
        usesViaFabricPlus && VfpCompatibility.INSTANCE.isOlderThanOrEqual1_21_11
    }.onFailure {
        logger.error("Failed to check if the server is using 1.21.11", it)
    }.getOrDefault(false)

val isOlderThan26_3: Boolean
    get() = runCatching {
        // Check if the ViaFabricPlus mod is loaded - prevents from causing too many exceptions
        usesViaFabricPlus && VfpCompatibility.INSTANCE.isOlderThan26_3
    }.onFailure {
        logger.error("Failed to check if the server is using a pre-26.3 protocol", it)
    }.getOrDefault(false)

val isOlderThanOrEqual1_11_1: Boolean
    get() = runCatching {
        // Check if the ViaFabricPlus mod is loaded - prevents from causing too many exceptions
        usesViaFabricPlus && VfpCompatibility.INSTANCE.isOlderThanOrEqual1_11_1
    }.onFailure {
        logger.error("Failed to check if the server is using 1.11.1", it)
    }.getOrDefault(false)

fun selectProtocolVersion(protocolId: Int) {
    // Check if the ViaFabricPlus mod is loaded - prevents from causing too many exceptions
    if (usesViaFabricPlus) {
        VfpCompatibility.INSTANCE.unsafeSelectProtocolVersion(protocolId)
    } else {
        error("ViaFabricPlus is not loaded")
    }
}

fun openVfpProtocolSelection() {
    // Check if the ViaFabricPlus mod is loaded
    if (!usesViaFabricPlus) {
        logger.error("ViaFabricPlus is not loaded")
        return
    }

    VfpCompatibility.INSTANCE.unsafeOpenVfpProtocolSelection()
}

@Suppress("FunctionName")
fun send1_8SignUpdate(blockPos: BlockPos, lines: Array<String>) {
    require(usesViaFabricPlus) { "ViaFabricPlus is missing" }
    require(isEqual1_8) { "Not 1.8 protocol" }

    VfpCompatibility1_8.INSTANCE.sendSignUpdate(blockPos, lines)
}

@Suppress("FunctionName")
fun send1_8PlayerInput(sideways: Float, forward: Float, jumping: Boolean, sneaking: Boolean) {
    require(usesViaFabricPlus) { "ViaFabricPlus is missing" }
    require(isEqual1_8) { "Not 1.8 protocol" }

    VfpCompatibility1_8.INSTANCE.sendPlayerInput(sideways, forward, jumping, sneaking)
}
