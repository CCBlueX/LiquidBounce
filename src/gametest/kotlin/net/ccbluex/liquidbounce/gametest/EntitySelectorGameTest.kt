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

package net.ccbluex.liquidbounce.gametest

import net.ccbluex.gametest.harness.SingleplayerGameTest
import net.ccbluex.gametest.harness.action.summon
import net.ccbluex.liquidbounce.config.types.group.ValueGroup
import net.ccbluex.liquidbounce.features.module.modules.render.esp.ModuleESP
import net.ccbluex.liquidbounce.gametest.harness.configure
import net.ccbluex.liquidbounce.gametest.harness.enable
import net.ccbluex.liquidbounce.gametest.harness.setting
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.EntityTypes

class EntitySelectorGameTest : SingleplayerGameTest({
    context.restoring(ModuleESP) {
        run("difficulty easy")
        summon("minecraft:creeper", origin.offset(2, 0, 4), "{NoAI:1b,Silent:1b}")
        summon("minecraft:husk", origin.offset(-2, 0, 4), "{NoAI:1b,Silent:1b}")
        enable(ModuleESP)
        awaitClient("both mobs to be targets") {
            EntityTypes.CREEPER in targetTypes() && EntityTypes.HUSK in targetTypes()
        }

        val entities = ModuleESP.setting<Any>("Entities") as ValueGroup
        client { entities.setting<MutableSet<EntityType<*>>>("EntityTypes").get() += EntityTypes.CREEPER }
        awaitClient("the creeper to leave the targets") {
            EntityTypes.CREEPER !in targetTypes() && EntityTypes.HUSK in targetTypes()
        }

        configure(entities, "EntityTypeFilter" to "Whitelist")
        awaitClient("the creeper to be the only target") { targetTypes() == setOf(EntityTypes.CREEPER) }
    }
})

private fun targetTypes() = ModuleESP.targets.mapTo(HashSet()) { it.type }
