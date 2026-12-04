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
import net.ccbluex.liquidbounce.config.ConfigSystem
import net.ccbluex.liquidbounce.config.types.group.ValueGroup
import net.ccbluex.liquidbounce.features.global.GlobalSettingsTarget
import net.ccbluex.liquidbounce.features.module.modules.render.esp.ModuleESP
import net.ccbluex.liquidbounce.gametest.harness.configure
import net.ccbluex.liquidbounce.gametest.harness.enable
import net.ccbluex.liquidbounce.gametest.harness.setting
import net.ccbluex.liquidbounce.utils.combat.Targets
import net.ccbluex.liquidbounce.utils.combat.shouldBeAttacked
import net.minecraft.world.entity.EntityType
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

            client { GlobalSettingsTarget.visual.entityTypes() += EntityTypes.CREEPER }
            awaitClient("the creeper to leave the visual targets") {
                EntityTypes.CREEPER !in espTypes() && EntityTypes.HUSK in espTypes()
            }

            val customTargets = ModuleESP.setting<Any>("CustomTargets") as ValueGroup
            client { customTargets.entityTypes() += EntityTypes.CREEPER }
            configure(customTargets, "EntityTypeFilter" to "Whitelist", "Enabled" to true)
            awaitClient("the creeper to be the only target of ESP") { espTypes() == setOf(EntityTypes.CREEPER) }

            client { minecraft ->
                val husk = checkNotNull(minecraft.level).entitiesForRendering().first { it.type === EntityTypes.HUSK }
                check(husk.shouldBeAttacked()) { "the husk is no combat target" }
                GlobalSettingsTarget.combat.entityTypes() += EntityTypes.HUSK
                check(!husk.shouldBeAttacked()) { "the husk is still a combat target" }

                ConfigSystem.deserializeValueGroup(
                    GlobalSettingsTarget,
                    """{"name":"Targets","value":[{"name":"Visual","value":["Passive"]}]}""",
                )
                val categories = GlobalSettingsTarget.visual.criteria.categories.get()
                check(categories == setOf(Targets.PASSIVE)) { "categories of an old config became $categories" }
            }
        } finally {
            client { ConfigSystem.deserializeValueGroup(GlobalSettingsTarget, savedTargets) }
        }
    }
})

private fun ValueGroup.entityTypes() = setting<MutableSet<EntityType<*>>>("EntityTypes").get()

private fun espTypes() = ModuleESP.targets.mapTo(HashSet()) { it.type }
