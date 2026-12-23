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
import net.ccbluex.liquidbounce.utils.item.armorValue
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.data.registries.VanillaRegistries
import net.minecraft.resources.Identifier
import net.minecraft.world.damagesource.CombatRules
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.item.alchemy.PotionContents
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.TestInstance
import kotlin.jvm.optionals.getOrNull
import kotlin.test.Test
import kotlin.test.assertEquals

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class HeldItemClassTest {

    @BeforeAll
    fun setUp() {
        MinecraftBootstrap.ensureInitialized()
        BuiltInRegistries.DATA_COMPONENT_INITIALIZERS.build(VanillaRegistries.createWorldLookup())
            .forEach { it.apply() }
    }

    @Test
    fun `every item has the class and armor the network was trained with`() {
        val differences = fixture("items").mapNotNull { (name, held, armor, entity) ->
            val stack = stackOf(name) ?: return@mapNotNull null
            val expected = Triple(HeldItemClass.entries[held.toInt()], armor, EntityClass.entries[entity.toInt()])
            val actual = Triple(
                HeldItemClass.of(stack),
                if (armor == "-") armor else (stack.armorValue / CombatRules.MAX_ARMOR).toFloat().toString(),
                EntityClass.of(stack),
            )
            "$name is $actual, expected $expected".takeIf { actual != expected }
        }

        assertEquals(emptyList(), differences)
    }

    @Test
    fun `an empty hand has no class`() = assertEquals(HeldItemClass.NONE, HeldItemClass.of(ItemStack.EMPTY))

    private fun stackOf(name: String): ItemStack? {
        val id = Identifier.parse(name.substringBefore('/'))
        val potion = name.substringAfter('/', "").ifEmpty { null }
            ?: return BuiltInRegistries.ITEM.getOptional(id).getOrNull()?.let(::ItemStack)
        return BuiltInRegistries.POTION.get(Identifier.parse(potion)).getOrNull()
            ?.let { PotionContents.createItemStack(Items.SPLASH_POTION, it) }
    }
}
