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
import it.unimi.dsi.fastutil.objects.ObjectLinkedOpenHashSet
import it.unimi.dsi.fastutil.objects.ReferenceOpenHashSet
import net.ccbluex.liquidbounce.config.types.ValueType
import net.ccbluex.liquidbounce.config.types.group.ToggleableValueGroup
import net.ccbluex.liquidbounce.config.types.group.ValueGroup
import net.ccbluex.liquidbounce.config.types.list.GroupOrElement
import net.ccbluex.liquidbounce.event.EventListener
import net.ccbluex.liquidbounce.utils.collection.Filter
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EntityType
import java.util.EnumSet
import java.util.TreeSet

internal class TargetCriteria(group: ValueGroup, default: Set<Targets>, choices: Set<Targets>) {

    private val groups = EnumSet.noneOf(Targets::class.java)
    private val entityTypes = ReferenceOpenHashSet<EntityType<*>>()

    val entities = group.registryList(
        "Entities",
        default.mapTo(ObjectLinkedOpenHashSet<GroupOrElement<Targets, EntityType<*>>>()) { GroupOrElement.Group(it) },
        ValueType.LIVING_ENTITY_TYPE,
        choices,
    ).onChanged(::split)
    private val usernameFilter by group.enumChoice("UsernameFilter", Filter.BLACKLIST)
    private val usernames by group.textList("Usernames", TreeSet(String.CASE_INSENSITIVE_ORDER))

    init {
        split(entities.get())
    }

    private fun split(entries: Collection<GroupOrElement<Targets, EntityType<*>>>) {
        groups.clear()
        entityTypes.clear()
        for (entry in entries) {
            when (entry) {
                is GroupOrElement.Group -> groups += entry.group
                is GroupOrElement.Element -> entityTypes += entry.element
            }
        }
    }

    fun shouldShow(entity: Entity) = groups.shouldShow(entity, this)

    fun shouldAttack(entity: Entity) = groups.shouldAttack(entity, this)

    fun lists(type: EntityType<*>) = type in entityTypes

    fun acceptsUsername(name: String) = usernameFilter(name, usernames)

    fun toggle(group: Targets): Boolean {
        val entries = entities.get()
        val entry = GroupOrElement.Group(group)
        val isListed = !entries.remove(entry) && entries.add(entry)
        entities.set(entries) { }
        return isListed
    }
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
            val entities = JsonObject()
            entities.addProperty("name", criteria.entities.name)
            entities.add("value", JsonArray().apply {
                for (tag in stored) {
                    Targets.entries.find { it.tag == tag.asString }?.let { add(it.key) }
                }
            })
            jsonObject.add("value", JsonArray().apply { add(entities) })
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
