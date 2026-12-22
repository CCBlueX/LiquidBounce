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
import net.ccbluex.liquidbounce.features.module.modules.misc.ModuleTeams
import net.ccbluex.liquidbounce.utils.client.player
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.LivingEntity
import java.util.EnumSet

internal class TargetCriteria(group: ValueGroup, default: Set<Targets>, choices: Set<Targets>) {

    private val targets = EnumSet.noneOf(Targets::class.java)
    private val entityTypes = ReferenceOpenHashSet<EntityType<*>>()

    val entities = group.registryList(
        "Entities",
        default.filter(Targets::isCategory)
            .mapTo(ObjectLinkedOpenHashSet<GroupOrElement<Targets, EntityType<*>>>()) { GroupOrElement.Group(it) },
        ValueType.LIVING_ENTITY_TYPE,
        choices.filter(Targets::isCategory),
    )

    val allow = group.multiEnumChoice(
        "Allow",
        default.filterNotTo(EnumSet.noneOf(Targets::class.java), Targets::isCategory),
        choices.filterNotTo(EnumSet.noneOf(Targets::class.java), Targets::isCategory),
    )

    init {
        entities.onChanged { update() }
        allow.onChanged { update() }
        update()
    }

    private fun update() {
        targets.clear()
        entityTypes.clear()
        targets += allow.get()
        for (entry in entities.get()) {
            when (entry) {
                is GroupOrElement.Group -> targets += entry.group
                is GroupOrElement.Element -> entityTypes += entry.element
            }
        }
    }

    fun shouldShow(entity: Entity) = targets.shouldShow(entity, this) && (Targets.TEAMMATES in targets ||
        entity === player || entity !is LivingEntity || !ModuleTeams.isInClientPlayersTeam(entity))

    fun shouldAttack(entity: Entity) = targets.shouldAttack(entity, this)

    fun lists(type: EntityType<*>) = type in entityTypes

    fun toggle(target: Targets): Boolean {
        if (!target.isCategory) {
            return allow.toggle(target)
        }

        val entries = entities.get()
        val entry = GroupOrElement.Group(target)
        val isListed = !entries.remove(entry) && entries.add(entry)
        entities.set(entries) { }
        return isListed
    }
}

internal class TargetsValueGroup(
    name: String,
    val default: Set<Targets>,
    val choices: Set<Targets>,
) : ValueGroup(name) {

    val criteria = TargetCriteria(this, default, choices)

    override fun prepareDeserialize(jsonObject: JsonObject) {
        val stored = jsonObject.getAsJsonArray("value")
        if (stored.any { it.isJsonObject }) {
            return
        }

        val (categories, states) = stored.mapNotNull { tag -> Targets.entries.find { it.tag == tag.asString } }
            .partition(Targets::isCategory)
        val teammates = listOfNotNull(Targets.TEAMMATES.takeIf { it in choices })
        jsonObject.add("value", JsonArray().apply {
            add(storedValue(criteria.entities.name, categories.map { it.key }))
            add(storedValue(criteria.allow.name, (states + teammates).map { it.tag }))
        })
    }

    private fun storedValue(name: String, values: List<String>) = JsonObject().apply {
        addProperty("name", name)
        add("value", JsonArray().apply { values.forEach { add(it) } })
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
