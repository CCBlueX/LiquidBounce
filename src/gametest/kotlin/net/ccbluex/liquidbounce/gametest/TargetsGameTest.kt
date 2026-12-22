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

import net.ccbluex.fastutil.enumSetOf
import net.ccbluex.gametest.harness.SingleplayerGameTest
import net.ccbluex.gametest.harness.action.summon
import net.ccbluex.liquidbounce.config.ConfigSystem
import net.ccbluex.liquidbounce.config.types.group.ValueGroup
import net.ccbluex.liquidbounce.config.types.list.GroupOrElement
import net.ccbluex.liquidbounce.features.global.GlobalSettingsTarget
import net.ccbluex.liquidbounce.features.module.modules.render.esp.ModuleESP
import net.ccbluex.liquidbounce.gametest.harness.configure
import net.ccbluex.liquidbounce.gametest.harness.enable
import net.ccbluex.liquidbounce.gametest.harness.setting
import net.ccbluex.liquidbounce.utils.combat.Targets
import net.ccbluex.liquidbounce.utils.combat.shouldBeAttacked
import net.ccbluex.liquidbounce.utils.combat.targetCategories
import net.minecraft.world.entity.EntityTypes

class TargetsGameTest : SingleplayerGameTest({
    val savedTargets = client { ConfigSystem.serializeValueGroup(GlobalSettingsTarget) }
    context.restoring(ModuleESP) {
        try {
            run("difficulty easy")
            summon("minecraft:creeper", origin.offset(2, 0, 4), "{NoAI:1b,Silent:1b}")
            summon("minecraft:husk", origin.offset(-2, 0, 4), "{NoAI:1b,Silent:1b}")
            enable(ModuleESP)
            awaitClient("both mobs to be targets") {
                EntityTypes.CREEPER in espTypes() && EntityTypes.HUSK in espTypes()
            }

            client { GlobalSettingsTarget.visual.criteria.entities.setByString("#players,minecraft:creeper") }
            awaitClient("the creeper to be the only visual target") { espTypes() == setOf(EntityTypes.CREEPER) }

            val customTargets = ModuleESP.setting<Any>("CustomTargets") as ValueGroup
            configure(customTargets, "Entities" to "minecraft:husk", "Enabled" to true)
            awaitClient("the husk to be the only target of ESP") { espTypes() == setOf(EntityTypes.HUSK) }

            run("team add allies")
            run("team join allies @a")
            run("team join allies @e[type=minecraft:husk]")
            configure(customTargets, "Allow" to enumSetOf(Targets.INVISIBLE))
            awaitClient("the husk in the player's team to be hidden") { espTypes().isEmpty() }
            configure(customTargets, "Allow" to enumSetOf(Targets.INVISIBLE, Targets.TEAMMATES))
            awaitClient("the allowed teammate to be shown") { espTypes() == setOf(EntityTypes.HUSK) }
            run("team remove allies")

            client { minecraft ->
                val level = checkNotNull(minecraft.level)
                val categories = level.targetCategories().toMap()
                for ((type, category) in listOf(
                    EntityTypes.PLAYER to Targets.PLAYERS,
                    EntityTypes.ZOMBIFIED_PIGLIN to Targets.HOSTILE,
                    EntityTypes.SLIME to Targets.HOSTILE,
                    EntityTypes.HOGLIN to Targets.HOSTILE,
                    EntityTypes.IRON_GOLEM to Targets.ANGERABLE,
                    EntityTypes.COD to Targets.WATER_CREATURE,
                    EntityTypes.SQUID to Targets.WATER_CREATURE,
                    EntityTypes.AXOLOTL to Targets.WATER_CREATURE,
                    EntityTypes.COW to Targets.PASSIVE,
                )) {
                    check(categories[type] == category) { "$type is listed under ${categories[type]}" }
                }

                val husk = level.entitiesForRendering().first { it.type === EntityTypes.HUSK }
                check(husk.shouldBeAttacked()) { "the husk is no combat target" }
                GlobalSettingsTarget.combat.criteria.entities.setByString("#players")
                check(!husk.shouldBeAttacked()) { "the husk is still a combat target" }
                GlobalSettingsTarget.combat.criteria.entities.setByString("#players,minecraft:husk")
                check(husk.shouldBeAttacked()) { "the listed husk is no combat target" }

                ConfigSystem.deserializeValueGroup(
                    GlobalSettingsTarget,
                    """{"name":"Targets","value":[{"name":"Visual","value":["Passive","Invisible"]}]}""",
                )
                val criteria = GlobalSettingsTarget.visual.criteria
                val entities = criteria.entities.get()
                check(entities == setOf(GroupOrElement.Group(Targets.PASSIVE))) { "the categories became $entities" }
                val allow = criteria.allow.get()
                check(allow == setOf(Targets.INVISIBLE, Targets.TEAMMATES)) { "the old states became $allow" }
            }
        } finally {
            client { ConfigSystem.deserializeValueGroup(GlobalSettingsTarget, savedTargets) }
        }
    }
})

private fun espTypes() = ModuleESP.targets.mapTo(HashSet()) { it.type }
