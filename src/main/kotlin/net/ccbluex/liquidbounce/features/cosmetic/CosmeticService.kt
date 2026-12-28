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
package net.ccbluex.liquidbounce.features.cosmetic

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import net.ccbluex.liquidbounce.api.core.withScope
import net.ccbluex.liquidbounce.api.models.auth.ClientAccount
import net.ccbluex.liquidbounce.api.models.cosmetics.Cosmetic
import net.ccbluex.liquidbounce.api.models.cosmetics.CosmeticCategory
import net.ccbluex.liquidbounce.api.services.cosmetics.CosmeticApi
import net.ccbluex.liquidbounce.config.types.group.ValueGroup
import net.ccbluex.liquidbounce.event.EventListener
import net.ccbluex.liquidbounce.event.events.DisconnectEvent
import net.ccbluex.liquidbounce.event.events.SessionEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.event.suspendHandler
import net.ccbluex.liquidbounce.utils.client.Chronometer
import net.ccbluex.liquidbounce.utils.client.clientLogger
import net.ccbluex.liquidbounce.utils.client.mc
import net.ccbluex.liquidbounce.utils.kotlin.toMD5
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * A more reliable, safer and stress reduced cosmetics service
 *
 * It will frequently update all carriers of cosmetics into a set with their MD5-hashed UUID.
 * This allows to only request cosmetics of a carrier when it is needed.
 *
 * We know this might cause sometimes users to not have their cosmetics
 * shown immediately when account switches, but we can reduce the stress
 * on the API and the connection of the user.
 */
object CosmeticService : EventListener, ValueGroup("Cosmetics") {

    private val logger = clientLogger("CosmeticService")

    private const val REFRESH_DELAY = 60000L // Every minute should update

    /**
     * Collection of all cape carriers on the API.
     * We start with an empty list, which will be updated by the refreshCapeCarriers
     * function frequently based on the REFRESH_DELAY.
     */
    internal var carriers = emptySet<String>()
    internal val carriersCosmetics = ConcurrentHashMap<UUID, Set<Cosmetic>>()

    private val lastUpdate = Chronometer()
    private val refreshing = Mutex()

    /**
     * Refresh cosmetic carriers if needed from the API in a MD5-hashed UUID set.
     * It will only refresh when the REFRESH_DELAY has passed or when [force] is true,
     * and waits for a refresh that is already running.
     *
     * @return the failure if the API did not provide the carriers
     */
    suspend fun refreshCarriers(force: Boolean = false): Result<Unit> = refreshing.withLock {
        if (!force && !lastUpdate.hasElapsed(REFRESH_DELAY)) {
            return@withLock Result.success(Unit)
        }

        // Reset first, a failed refresh is not repeated before the REFRESH_DELAY has passed either
        lastUpdate.reset()

        runCatching {
            carriers = CosmeticApi.getCarriers()

            // The refreshes that lookups start every minute stay out of the log
            if (force) {
                logger.info("Successfully loaded ${carriers.size} cosmetics carriers.")
            }
        }.onFailure {
            logger.error("Failed to refresh cape carriers due to error.", it)
        }
    }

    fun fetchCosmetic(uuid: UUID, category: CosmeticCategory, done: (Cosmetic) -> Unit = { }) {
        val clientAccount = ClientAccountManager.clientAccount

        // Check if the client account is available and the requested UUID is the same as the session UUID
        if ((uuid == mc.user.profileId || uuid == mc.player?.uuid) && clientAccount != ClientAccount.EMPTY_ACCOUNT) {
            // Pre-allocate a set to prevent multiple requests
            val pendingCosmetics = hashSetOf<Cosmetic>()
            val cosmetics = synchronized(clientAccount) {
                clientAccount.cosmetics ?: pendingCosmetics.also { clientAccount.cosmetics = it }
            }
            if (cosmetics !== pendingCosmetics) {
                done(cosmetics.find { cosmetic -> cosmetic.category == category } ?: return)
                return
            }

            // Update cosmetics
            withScope {
                runCatching {
                    clientAccount.updateCosmetics()
                }.onFailure { error ->
                    logger.error("Failed to update cosmetics of the current account.", error)
                    // Keep the placeholder as a cooldown so render-path lookups do not retry every frame
                    withScope {
                        delay(REFRESH_DELAY)
                        synchronized(clientAccount) {
                            if (clientAccount.cosmetics === pendingCosmetics) {
                                clientAccount.cosmetics = null
                            }
                        }
                    }
                }

                clientAccount.cosmetics?.let { cosmetics ->
                    done(cosmetics.find { cosmetic -> cosmetic.category == category } ?: return@withScope)
                }
            }
            return
        }

        // Does not wait for the refresh, a later lookup sees the new carriers
        if (lastUpdate.hasElapsed(REFRESH_DELAY)) {
            withScope { refreshCarriers() }
        }

        fetchCarrierCosmetic(uuid, category, done)
    }

    private fun fetchCarrierCosmetic(uuid: UUID, category: CosmeticCategory, done: (Cosmetic) -> Unit) {
        if (uuid.toMD5() !in carriers) {
            return
        }

        // Pre-allocate a set to prevent multiple requests
        val pendingCosmetics = hashSetOf<Cosmetic>()
        val cosmetics = carriersCosmetics.putIfAbsent(uuid, pendingCosmetics) ?: pendingCosmetics
        if (cosmetics !== pendingCosmetics) {
            done(cosmetics.find { cosmetic -> cosmetic.category == category } ?: return)
            return
        }

        withScope {
            runCatching {
                val cosmetics = CosmeticApi.getCarrierCosmetics(uuid)
                carriersCosmetics.computeIfPresent(uuid) { _, current ->
                    if (current === pendingCosmetics) cosmetics else current
                }

                done(cosmetics.find { cosmetic -> cosmetic.category == category } ?: return@runCatching)
            }.onFailure { error ->
                logger.error("Failed to get cosmetics of carrier $uuid", error)
                // Keep the placeholder as a cooldown so render-path lookups do not retry every frame
                withScope {
                    delay(REFRESH_DELAY)
                    carriersCosmetics.computeIfPresent(uuid) { _, current ->
                        if (current === pendingCosmetics) null else current
                    }
                }
            }
        }
    }

    fun clearCaches() {
        carriersCosmetics.clear()
        val clientAccount = ClientAccountManager.clientAccount
        synchronized(clientAccount) {
            clientAccount.cosmetics = null
        }
    }

    fun getCosmetic(uuid: UUID, category: CosmeticCategory): Cosmetic? {
        fetchCosmetic(uuid, category)

        // Check if the client account is available and the requested UUID is the same as the session UUID
        val clientAccount = ClientAccountManager.clientAccount

        if ((uuid == mc.user.profileId || uuid == mc.player?.uuid) && clientAccount != ClientAccount.EMPTY_ACCOUNT) {
            clientAccount.cosmetics?.let { cosmetics ->
                return cosmetics.find { cosmetic -> cosmetic.category == category }
            }
        }

        if (uuid.toMD5() !in carriers) {
            return null
        }

        return carriersCosmetics[uuid]?.find { cosmetic -> cosmetic.category == category }
    }

    fun hasCosmetic(uuid: UUID, category: CosmeticCategory) = getCosmetic(uuid, category) != null

    private suspend fun transferTemporaryOwnership(uuid: UUID) {
        val clientAccount = ClientAccountManager.clientAccount
        if (clientAccount == ClientAccount.EMPTY_ACCOUNT) {
            return
        }

        runCatching {
            clientAccount.transferTemporaryOwnership(uuid)
        }.onSuccess {
            logger.info("Transferred cape ownership to $uuid")

            // Refresh carriers after transfer
            refreshCarriers(true)
        }.onFailure {
            logger.error("Failed to transfer cosmetic ownership to $uuid", it)
        }
    }

    @Suppress("unused")
    private val sessionHandler = suspendHandler<SessionEvent> {
        val session = it.session

        // Check if the account is valid
        if (session.accessToken.length < 2) {
            return@suspendHandler
        }
        val uuid = session.profileId

        transferTemporaryOwnership(uuid)
    }

    @Suppress("unused")
    private val disconnectHandler = handler<DisconnectEvent> {
        carriersCosmetics.clear()
    }

}

