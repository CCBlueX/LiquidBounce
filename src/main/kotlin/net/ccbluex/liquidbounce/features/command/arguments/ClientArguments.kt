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
import com.mojang.brigadier.exceptions.CommandSyntaxException
import com.mojang.brigadier.suggestion.Suggestions
import com.mojang.brigadier.suggestion.SuggestionsBuilder
import net.ccbluex.liquidbounce.features.command.CommandException
import net.ccbluex.liquidbounce.features.command.brigadier.ClientCommandSource
import net.ccbluex.liquidbounce.lang.translation
import net.minecraft.commands.Commands
import net.minecraft.commands.arguments.ResourceArgument
import net.minecraft.commands.arguments.coordinates.Coordinates
import net.minecraft.commands.arguments.coordinates.LocalCoordinates
import net.minecraft.commands.arguments.coordinates.WorldCoordinate
import net.minecraft.commands.arguments.coordinates.WorldCoordinates
import net.minecraft.commands.arguments.item.ItemArgument
import net.minecraft.commands.arguments.item.ItemInput
import net.minecraft.commands.suggestions.SuggestionContext
import net.minecraft.core.Holder
import net.minecraft.core.Registry
import net.minecraft.resources.ResourceKey
import net.minecraft.world.phys.Vec3
import java.util.concurrent.CompletableFuture

/**
 * Creates the vanilla [ItemArgument], accepting exactly what `/give` does
 * (`id`, `minecraft:id`, `[id|components]`).
 *
 * The registry lookup used to resolve the item comes from the parse context, which
 * [ClientCommandSource] supplies.
 */
fun itemArgument(): ArgumentType<ItemInput> = ItemArgument.item()

/**
 * Creates the vanilla [ResourceArgument] for the registry identified by [key],
 * parsing to a type-safe [Holder.Reference] with vanilla errors and suggestions.
 *
 * Vanilla erases the registry's element type in the returned [ArgumentType] because the
 * element is resolved through the parse context rather than the argument; the cast
 * restores it for callers.
 */
@Suppress("UNCHECKED_CAST")
fun <T : Any> resourceArgument(
    key: ResourceKey<out Registry<T>>,
): ArgumentType<Holder.Reference<T>> =
    ResourceArgument.resource(key) as ArgumentType<Holder.Reference<T>>

/**
 * Client shell over the vanilla coordinate parsing ([Coordinates.parseXYZ]). Only
 * position resolution differs from vanilla: the vanilla getters require a server-side
 * [net.minecraft.commands.CommandSourceStack], so [getPosition] resolves against the
 * local player instead.
 */
class Vec3ArgumentType(
    private val centerCorrect: Boolean = true,
) : ArgumentType<Coordinates> {

    @Throws(CommandSyntaxException::class)
    override fun parse(reader: StringReader): Coordinates =
        Coordinates.parseXYZ(
            reader,
            WorldCoordinate.doubleParser(centerCorrect),
            WorldCoordinate.DOUBLE_PARSER_CORNER,
        )

    override fun <S> listSuggestions(
        context: CommandContext<S>,
        builder: SuggestionsBuilder,
    ): CompletableFuture<Suggestions> {
        val source = context.source as? SuggestionContext ?: return Suggestions.empty()
        val remainder = builder.remaining
        val coordinates = if (remainder.isNotEmpty() && remainder[0] == '^') {
            listOf(SuggestionContext.TextCoordinates.DEFAULT_LOCAL)
        } else {
            source.absoluteCoordinates()
        }
        return SuggestionContext.suggestCoordinates(
            remainder,
            coordinates,
            builder,
            Commands.createValidator { value -> parse(StringReader(value)) },
        )
    }

    override fun getExamples(): Collection<String> = EXAMPLES

    companion object {
        private val EXAMPLES = listOf("0 0 0", "~ ~ ~", "^ ^ ^", "^1 ^ ^-5", "0.1 -0.5 .9", "~0.5 ~1 ~-5")

        /**
         * Reads the resolved position for the parsed [name] argument. Relative (`~`)
         * coordinates resolve against the player, local (`^`) against the look direction.
         *
         * Defaults to the vanilla `Vec3Argument.vec3()` behavior (`centerCorrect = true`),
         * which centers integer block positions on x/z.
         */
        fun getPosition(context: CommandContext<ClientCommandSource>, name: String): Vec3 {
            val coordinates = context.getArgument(name, Coordinates::class.java)
            val player = ClientCommandSource.playerOrNull
                ?: throw CommandException(translation("liquidbounce.commandManager.notIngame"))
            val origin = player.position()
            val rotation = player.rotationVector
            return when (coordinates) {
                is WorldCoordinates ->
                    Vec3(coordinates.x().get(origin.x), coordinates.y().get(origin.y), coordinates.z().get(origin.z))
                is LocalCoordinates.XYZ -> coordinates.apply(origin, rotation)
                is LocalCoordinates.XZ -> coordinates.apply(origin, rotation)
                else -> error("Unexpected Coordinates implementation: ${coordinates::class}")
            }
        }
    }
}
