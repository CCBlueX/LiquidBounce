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
import com.mojang.brigadier.arguments.ArgumentType
import com.mojang.brigadier.context.CommandContext
import com.mojang.brigadier.suggestion.Suggestions
import com.mojang.brigadier.suggestion.SuggestionsBuilder
import java.util.concurrent.CompletableFuture

interface ClientArgumentType<T> : ArgumentType<T> {

    val isGreedy: Boolean
        get() = false

    fun parse(reader: StringReader, parameterName: String): T

    override fun parse(reader: StringReader): T =
        error("${this.javaClass.simpleName} requires a parameter name")

}

internal class NamedArgumentType<T>(
    private val parameterName: String,
    private val delegate: ClientArgumentType<T>,
) : ArgumentType<T> {

    val isGreedy: Boolean
        get() = delegate.isGreedy

    override fun parse(reader: StringReader): T = delegate.parse(reader, parameterName)

    override fun <S> listSuggestions(
        context: CommandContext<S>,
        builder: SuggestionsBuilder,
    ): CompletableFuture<Suggestions> = delegate.listSuggestions(context, builder)

    override fun getExamples(): Collection<String> = delegate.getExamples()

}

@Suppress("UNCHECKED_CAST")
internal fun <T> ArgumentType<T>.withParameterName(parameterName: String): ArgumentType<T> =
    if (this is ClientArgumentType<*>) {
        NamedArgumentType(parameterName, this as ClientArgumentType<T>)
    } else {
        this
    }
