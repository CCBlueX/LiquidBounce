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

package net.ccbluex.liquidbounce.deeplearn.motion

import net.ccbluex.liquidbounce.test.MinecraftBootstrap
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.resources.Identifier
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.properties.Property
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.TestInstance
import kotlin.test.Test
import kotlin.test.assertEquals

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class BlockClassTest {

    @BeforeAll
    fun setUp() = MinecraftBootstrap.ensureInitialized()

    @Test
    fun `every block state has the class the network was trained with`() {
        val differences = fixture("blocks").flatMap { (name, type) ->
            statesOf(name).filter { BlockClass.of(it).ordinal != type.toInt() }
                .map { "$it is ${BlockClass.of(it)}, expected ${BlockClass.entries[type.toInt()]}" }
        }

        assertEquals(emptyList(), differences)
    }

    private fun statesOf(name: String): List<BlockState> {
        val block = BuiltInRegistries.BLOCK.getOptional(Identifier.parse(name.substringBefore('['))).orElse(null)
            ?: return emptyList()
        val values = name.substringAfter('[', "").removeSuffix("]").split(',').filter { it.isNotEmpty() }

        return block.stateDefinition.possibleStates.filter { state ->
            values.all { value ->
                val property = block.stateDefinition.getProperty(value.substringBefore('='))
                property == null || state.nameOf(property) == value.substringAfter('=')
            }
        }
    }

    private fun <T : Comparable<T>> BlockState.nameOf(property: Property<T>) = property.getName(getValue(property))
}
