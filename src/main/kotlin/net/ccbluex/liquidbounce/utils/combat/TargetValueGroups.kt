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

package net.ccbluex.liquidbounce.utils.combat

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import net.ccbluex.fastutil.objectRBTreeSetOf
import net.ccbluex.liquidbounce.config.types.group.ToggleableValueGroup
import net.ccbluex.liquidbounce.config.types.group.ValueGroup
import net.ccbluex.liquidbounce.event.EventListener
import net.ccbluex.liquidbounce.utils.collection.Filter
import net.ccbluex.liquidbounce.utils.collection.asComparator
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EntityType
import java.util.EnumSet
import java.util.TreeSet

internal class TargetCriteria(group: ValueGroup, default: EnumSet<Targets>, choices: EnumSet<Targets>) {

    val categories = group.multiEnumChoice("Categories", EnumSet.copyOf(default), choices)
    private val entityTypeFilter by group.enumChoice("EntityTypeFilter", Filter.BLACKLIST)
    private val entityTypes by group.entityTypes(
        "EntityTypes",
        objectRBTreeSetOf(BuiltInRegistries.ENTITY_TYPE.asComparator()),
    )
    private val usernameFilter by group.enumChoice("UsernameFilter", Filter.BLACKLIST)
    private val usernames by group.textList("Usernames", TreeSet(String.CASE_INSENSITIVE_ORDER))

    fun shouldShow(entity: Entity) = categories.get().shouldShow(entity, this)

    fun shouldAttack(entity: Entity) = categories.get().shouldAttack(entity, this)

    fun listsEntityType(type: EntityType<*>) = when (entityTypeFilter) {
        Filter.WHITELIST -> type in entityTypes
        Filter.BLACKLIST -> if (type in entityTypes) false else null
    }

    fun acceptsUsername(name: String) = usernameFilter(name, usernames)
}

internal class TargetsValueGroup(
    name: String,
    val default: EnumSet<Targets>,
    val choices: EnumSet<Targets>,
) : ValueGroup(name) {

    val criteria = TargetCriteria(this, default, choices)

    override fun prepareDeserialize(jsonObject: JsonObject) {
        val stored = jsonObject.getAsJsonArray("value")
        if (stored.none { it.isJsonObject }) {
            val categories = JsonObject()
            categories.addProperty("name", criteria.categories.name)
            categories.add("value", stored)
            jsonObject.add("value", JsonArray().apply { add(categories) })
        }
    }
}

internal class CustomTargets(
    parent: EventListener?,
    private val global: TargetsValueGroup,
) : ToggleableValueGroup(parent, "CustomTargets", false) {

    private val own = TargetCriteria(this, global.default, global.choices)

    private val criteria
        get() = if (enabled) own else global.criteria

    fun shouldShow(entity: Entity) = criteria.shouldShow(entity)

    fun shouldAttack(entity: Entity) = criteria.shouldAttack(entity)

    fun findEnemies(minRange: Float, maxRange: Float) = world.findEnemies(minRange, maxRange, ::shouldAttack)

    fun findEnemy(range: ClosedFloatingPointRange<Float>) =
        findEnemies(range.start, range.endInclusive).minByOrNull { it.rightDouble() }?.key()
}
