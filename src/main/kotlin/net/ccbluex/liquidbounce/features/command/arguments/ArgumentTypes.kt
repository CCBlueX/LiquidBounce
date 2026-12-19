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
package net.ccbluex.liquidbounce.features.command.arguments

import com.mojang.brigadier.StringReader
import com.mojang.brigadier.context.CommandContext
import com.mojang.brigadier.suggestion.Suggestions
import com.mojang.brigadier.suggestion.SuggestionsBuilder
import net.ccbluex.liquidbounce.config.types.list.Tagged
import net.ccbluex.liquidbounce.features.command.brigadier.suggestChoices
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleManager
import java.util.concurrent.CompletableFuture
import kotlin.enums.enumEntries

private fun <T> Iterable<T>.findChoice(
    text: String,
    nameOf: (T) -> String,
    predicate: (T) -> Boolean = { true },
): T? = firstOrNull {
    predicate(it) && (nameOf(it).equals(text, true) ||
        (it as? Tagged)?.tagAliases?.any { alias -> alias.equals(text, true) } == true)
}

/**
 * Comma-separated multi-select argument, parsing to a [Set] of validated values.
 *
 * Mirrors the legacy `values`/`enumChoices` parameter presets (e.g. `.hide hide killaura,scaffold`):
 * the whole comma-separated token is validated and every name is matched case-insensitively.
 */
class MultiSelectArgumentType<T : Any>(
    private val all: Iterable<T>,
    private val nameOf: (T) -> String,
    private val predicate: (T) -> Boolean = { true },
) : ClientArgumentType<Set<T>> {

    override fun parse(reader: StringReader, parameterName: String): Set<T> {
        val sourceText = reader.readClientString()

        return buildSet {
            sourceText.split(',').forEach { token ->
                val value = all.findChoice(token, nameOf, predicate)
                    ?: throw CommandErrors.invalidChoice(reader, token, parameterName)
                add(value)
            }
        }
    }

    override fun getExamples(): Collection<String> = all.filter(predicate).map(nameOf)

    override fun <S> listSuggestions(
        context: CommandContext<S>,
        builder: SuggestionsBuilder,
    ): CompletableFuture<Suggestions> {
        val begin = builder.remaining
        val splitAt = begin.lastIndexOf(',') + 1
        val prefix = begin.substring(0, splitAt)
        val choicePrefix = begin.substring(splitAt)

        return builder.suggestChoices(
            all,
            nameOf,
            include = predicate,
            prefix = choicePrefix,
            suggestionPrefix = prefix,
        )
    }

}

/**
 * Single-choice argument over an enum-like set of tagged values: the tag is matched case-insensitively.
 */
class TaggedArgumentType<T : Tagged>(
    private val values: Collection<T>,
    private val predicate: (T) -> Boolean = { true },
) : ClientArgumentType<T> {

    override fun parse(reader: StringReader, parameterName: String): T {
        val sourceText = reader.readClientString()

        return values.findChoice(sourceText, Tagged::tag, predicate)
            ?: throw CommandErrors.invalidChoice(reader, sourceText, parameterName)
    }

    override fun getExamples(): Collection<String> = values.filter(predicate).map(Tagged::tag)

    override fun <S> listSuggestions(
        context: CommandContext<S>,
        builder: SuggestionsBuilder,
    ): CompletableFuture<Suggestions> {
        return builder.suggestChoices(values, Tagged::tag, include = predicate)
    }

    companion {
        inline operator fun <reified T> invoke(
            noinline predicate: (T) -> Boolean = { true },
        ) where T : Enum<T>, T : Tagged =
            TaggedArgumentType(enumEntries<T>(), predicate)
    }
}

/**
 * Single-choice module argument, mirroring the legacy `module()` parameter preset:
 * the module name is matched case-insensitively.
 */
class ModuleArgumentType(
    private val predicate: (ClientModule) -> Boolean = { true },
) : ClientArgumentType<ClientModule> {

    override fun parse(reader: StringReader, parameterName: String): ClientModule {
        val sourceText = reader.readClientString()

        return ModuleManager.findChoice(sourceText, ClientModule::name, predicate)
            ?: throw CommandErrors.noSuchModule(reader, sourceText)
    }

    override fun getExamples(): Collection<String> = ModuleManager.filter(predicate).map(ClientModule::name)

    override fun <S> listSuggestions(
        context: CommandContext<S>,
        builder: SuggestionsBuilder,
    ): CompletableFuture<Suggestions> {
        return builder.suggestChoices(ModuleManager, ClientModule::name, include = predicate)
    }

    companion {
        fun multi(predicate: (ClientModule) -> Boolean = { true }): MultiSelectArgumentType<ClientModule> =
            MultiSelectArgumentType(ModuleManager, ClientModule::name, predicate)
    }

}

/**
 * Reads every remaining whitespace-separated token of [reader], translating each one
 * through [parseToken]. The callback validates the token and throws a
 * [com.mojang.brigadier.exceptions.CommandSyntaxException] on invalid input.
 */
private inline fun <T> readGreedyTokens(reader: StringReader, parseToken: (String) -> T): List<T> = buildList {
    while (reader.canRead()) {
        if (reader.peek() == ' ') {
            reader.skip()
            continue
        }

        this.add(parseToken(reader.readClientString()))
    }
}

/**
 * Greedy multi-value argument that parses every remaining token as a tagged value,
 * mirroring the legacy `enumChoice(...).vararg()` parameter (one token per value).
 */
class MultiTaggedArgumentType<T : Any>(
    private val values: Collection<T>,
    private val tagOf: (T) -> String,
) : ClientArgumentType<List<T>> {

    override val isGreedy: Boolean
        get() = true

    override fun parse(reader: StringReader, parameterName: String): List<T> {
        val output = readGreedyTokens(reader) { sourceText ->
            values.findChoice(sourceText, tagOf)
                ?: throw CommandErrors.invalidChoice(reader, sourceText, parameterName)
        }

        if (output.isEmpty()) {
            throw CommandErrors.emptyMultiSelect(reader, parameterName)
        }

        return output
    }

    override fun getExamples(): Collection<String> = values.map(tagOf)

    override fun <S> listSuggestions(
        context: CommandContext<S>,
        builder: SuggestionsBuilder,
    ): CompletableFuture<Suggestions> {
        return builder.suggestChoices(values, tagOf)
    }

    companion {
        inline operator fun <reified T> invoke() where T : Enum<T>, T : Tagged =
            MultiTaggedArgumentType(enumEntries<T>(), Tagged::tag)
    }

}

/**
 * Boolean argument mirroring the legacy `boolean` parameter preset: accepts
 * `yes`/`on`/`true` and `no`/`off`/`false` (case-insensitive).
 */
object BooleanArgumentType : ClientArgumentType<Boolean> {

    private val EXAMPLES = listOf("true", "false")

    override fun parse(reader: StringReader, parameterName: String): Boolean {
        val sourceText = reader.readClientString()

        return when (sourceText.lowercase()) {
            "yes", "on", "true" -> true
            "no", "off", "false" -> false
            else -> throw CommandErrors.invalidBoolean(reader, sourceText, parameterName)
        }
    }

    override fun getExamples(): Collection<String> = EXAMPLES

    override fun <S> listSuggestions(
        context: CommandContext<S>,
        builder: SuggestionsBuilder,
    ): CompletableFuture<Suggestions> {
        return builder.suggestChoices(EXAMPLES, { it })
    }

}
