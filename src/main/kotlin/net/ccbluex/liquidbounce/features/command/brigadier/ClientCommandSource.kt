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
package net.ccbluex.liquidbounce.features.command.brigadier

import com.mojang.brigadier.context.CommandContext
import com.mojang.brigadier.suggestion.Suggestions
import com.mojang.brigadier.suggestion.SuggestionsBuilder
import net.ccbluex.liquidbounce.features.addon.AddonApi
import net.ccbluex.liquidbounce.features.module.MinecraftShortcuts
import net.ccbluex.liquidbounce.utils.client.NullableBypass.mc
import net.ccbluex.liquidbounce.utils.kotlin.orEmpty
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.client.player.LocalPlayer
import net.minecraft.commands.suggestions.SuggestionContext
import net.minecraft.core.HolderLookup
import net.minecraft.core.Registry
import net.minecraft.core.RegistryAccess
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.data.registries.VanillaRegistries
import net.minecraft.resources.Identifier
import net.minecraft.resources.ResourceKey
import net.minecraft.server.MinecraftServer
import net.minecraft.server.permissions.PermissionSet
import net.minecraft.world.entity.Entity
import net.minecraft.world.flag.FeatureFlagSet
import net.minecraft.world.flag.FeatureFlags
import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec3
import java.util.concurrent.CompletableFuture
import java.util.function.Predicate
import java.util.stream.Stream

/**
 * Lightweight command source for LiquidBounce client commands, mirroring the role of
 * Minecraft's `CommandSourceStack` on the server side.
 *
 * The client only executes commands in the local game context, so the source is a
 * singleton that exposes the current game state. `requires` predicates and handlers can
 * use [playerOrNull]/[levelOrNull]/[isIngame] to gate execution, while the inherited
 * [MinecraftShortcuts] properties stay non-null for use after the ingame check passed.
 *
 * Implements vanilla [SuggestionContext] (like the client's own `ClientSuggestionContext`)
 * so argument types such as `Vec3ArgumentType`, `ResourceArgument` and `ItemArgument`
 * resolve their suggestions through the source, instead of each provider hardcoding its
 * candidates. Every delegate falls back to an empty/static value when no server
 * connection exists (main menu, unit tests).
 */
@AddonApi
@Suppress("TooManyFunctions")
object ClientCommandSource : SuggestionContext {

    val playerOrNull: LocalPlayer?
        get() = mc()?.player

    val levelOrNull: ClientLevel?
        get() = mc()?.level

    val isIngame: Boolean
        get() = playerOrNull != null && levelOrNull != null

    /**
     * Registry lookups shared by command argument factories ([net.ccbluex.liquidbounce.features.command.arguments.itemArgument],
     * [net.ccbluex.liquidbounce.features.command.arguments.resourceArgument]):
     * the joined world's registries when available, otherwise the static vanilla lookup
     * so parse/suggestions keep working outside a world.
     */
    override fun holderLookups(): HolderLookup.Provider =
        (levelOrNull?.registryAccess() ?: VanillaRegistries.createWorldLookup()).filterFeatures(enabledFeatures())

    /**
     * Feature flags announced by the current server connection; the vanilla defaults
     * when no server is joined (main menu, unit tests).
     *
     * The `mc.connection` access is wrapped for the same reason as [holderLookups].
     */
    override fun enabledFeatures(): FeatureFlagSet =
        mc()?.connection?.enabledFeatures() ?: FeatureFlags.DEFAULT_FLAGS

    override fun permissions(): PermissionSet {
        // Mirrors ClientPacketListener: the local player carries the permission set the
        // server announced for us; without a player there are no permissions.
        return playerOrNull?.permissions() ?: PermissionSet.NO_PERMISSIONS
    }

    // Replicated from vanilla ClientSuggestionContext.onlinePlayerNames.
    override fun onlinePlayerNames(): Collection<String> =
        mc()?.connection?.onlinePlayers?.map { it.profile.name }.orEmpty()

    // Replicated from vanilla ClientSuggestionContext.allTeams.
    override fun allTeams(): Collection<String> =
        mc()?.connection?.scoreboard()?.teamNames.orEmpty()

    // Replicated from vanilla ClientSuggestionContext.availableSounds.
    override fun availableSounds(): Stream<Identifier> =
        mc()?.soundManager?.availableSounds?.stream().orEmpty()

    // Replicated from vanilla ClientSuggestionContext.availablePostEffects.
    override fun availablePostEffects(): Stream<Identifier> =
        mc()?.shaderManager?.availablePostEffects.orEmpty()

    /**
     * Server-driven custom tab completions require a request/response round-trip with a
     * pending-suggestions id owned by the vanilla `ClientSuggestionContext`; our client
     * commands never reach the server, so there is nothing to query - empty by design.
     */
    override fun customSuggestion(context: CommandContext<*>): CompletableFuture<Suggestions> =
        Suggestions.empty()

    override fun suggestObjectiveNames(
        context: CommandContext<*>,
        builder: SuggestionsBuilder,
    ): CompletableFuture<Suggestions> = Suggestions.empty()

    // Replicated from vanilla ClientSuggestionContext.
    override fun levels(): Set<ResourceKey<Level>> =
        mc()?.connection?.levels().orEmpty()

    override fun server(): MinecraftServer? = null

    override fun level(): Level? = levelOrNull

    override fun entity(): Entity? = playerOrNull

    override fun position(): Vec3 = playerOrNull?.position() ?: Vec3.ZERO

    /**
     * Synced world registries when a level is loaded; otherwise the static builtin
     * [RegistryAccess] (not [VanillaRegistries.createWorldLookup], which is only a
     * [HolderLookup.Provider] and is not a [RegistryAccess]).
     */
    fun registryAccess(): RegistryAccess =
        levelOrNull?.registryAccess()
            ?: RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY)

    /**
     * Registry element suggestions for argument types such as `ResourceArgument`.
     *
     * Replicated from vanilla `ClientSuggestionContext.suggestRegistryElements`, which
     * serves the request from the registries synced with the current server connection;
     * we resolve the same key against [registryAccess] instead. Client commands never
     * reach the server, so a missing key falls back to the static vanilla lookup instead
     * of issuing a [customSuggestion] request.
     */
    override fun <E : Any> suggestRegistryElements(
        context: CommandContext<*>,
        key: ResourceKey<out Registry<out E>>,
        elements: SuggestionContext.ElementSuggestionType,
        builder: SuggestionsBuilder,
        filter: Predicate<E>,
    ): CompletableFuture<Suggestions> {
        val holder = registryAccess().lookup(key).orElse(null)
            ?: holderLookups().lookup(key).orElse(null)
        if (holder != null) {
            suggestRegistryElements(holder, elements, builder, filter)
        }
        return builder.buildFuture()
    }
}
