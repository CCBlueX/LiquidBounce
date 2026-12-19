/*
 * This file is part of LiquidBounce (https://github.com/CCBlueX/LiquidBounce)
 *
 * Copyright (c) 2015 - 2026 CCBlueX
 *
 * LiquidBounce is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License, either version 3 of
 * the License, or (at your option) any later version.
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

import com.mojang.brigadier.suggestion.SuggestionProvider
import com.mojang.brigadier.suggestion.Suggestions
import com.mojang.brigadier.suggestion.SuggestionsBuilder
import net.ccbluex.liquidbounce.utils.client.logger
import net.ccbluex.liquidbounce.utils.client.mc
import net.minecraft.commands.suggestions.SuggestionContext
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executor
import java.util.function.Supplier

/**
 * Fills this builder with the [nameOf] names of [values] that pass [include] and whose name
 * starts with [prefix], ignoring case, then completes the suggestion future. Suggestions are
 * prepended with [suggestionPrefix].
 *
 * This is the shared skeleton of the suggestion providers of the client argument types
 * (enum choices, modules, tagged values and registry entries), which all follow the
 * "filter candidates by case-insensitive prefix and suggest their name" pattern.
 */
internal fun <T> SuggestionsBuilder.suggestChoices(
    values: Iterable<T>,
    nameOf: (T) -> String,
    include: (T) -> Boolean = { true },
    prefix: String = remaining,
    suggestionPrefix: String = "",
): CompletableFuture<Suggestions> {
    values.forEach {
        if (include(it) && nameOf(it).startsWith(prefix, true)) {
            suggest(suggestionPrefix + nameOf(it))
        }
    }
    return buildFuture()
}

/** Suggests the names of the players currently online (tab list), vanilla-filtered. */
fun <S> onlinePlayers() = suggestions<S> { ClientCommandSource.onlinePlayerNames() }

/**
 * Appends all elements from [strings] as suggestion, filtered by the vanilla
 * [SuggestionContext] matching (case-insensitive prefix / substring).
 */
fun <S> suggestions(vararg strings: String) = SuggestionProvider<S> { _, builder ->
    SuggestionContext.suggest(strings, builder)
}

/**
 * Appends all elements from [strings] as suggestion, filtered by the vanilla
 * [SuggestionContext] matching (case-insensitive prefix / substring).
 */
fun <S> suggestions(strings: Iterable<String>) = SuggestionProvider<S> { _, builder ->
    SuggestionContext.suggest(strings, builder)
}

/**
 * Appends all elements from [strings] as suggestion, filtered by the vanilla
 * [SuggestionContext] matching (case-insensitive prefix / substring).
 */
fun <S> suggestions(strings: () -> Iterable<String>?) = SuggestionProvider<S> { _, builder ->
    strings()?.let { SuggestionContext.suggest(it, builder) } ?: builder.buildFuture()
}

/**
 * Appends all elements from [strings] as suggestion.
 * The supplier function is invoked on [executor]; the resulting future completes on the
 * Minecraft main thread, mirroring vanilla where every suggestion future.
 */
fun <S> suggestions(
    executor: Executor,
    strings: Supplier<out Iterable<String>?>,
) = SuggestionProvider<S> { _, builder ->
    CompletableFuture.supplyAsync(strings, executor)
        .handle { candidates, error ->
            if (error != null) {
                logger.error("Failed to collect command suggestions", error)
                null
            } else {
                candidates
            }
        }
        .thenApplyAsync({ candidates ->
            candidates?.let { SuggestionContext.suggest(it, builder) }
            builder.build()
        }, mc)
}
