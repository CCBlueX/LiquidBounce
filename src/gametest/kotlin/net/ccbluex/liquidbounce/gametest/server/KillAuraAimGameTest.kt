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
package net.ccbluex.liquidbounce.gametest.server

import net.ccbluex.gametest.harness.Anticheat
import net.ccbluex.gametest.harness.GameTestScope
import net.ccbluex.gametest.harness.ServerGameTest
import net.ccbluex.gametest.harness.action.summon
import net.ccbluex.gametest.harness.action.teleport
import net.ccbluex.gametest.harness.verdict.ServerReport
import net.ccbluex.liquidbounce.features.module.modules.combat.killaura.KillAuraRotationsValueGroup
import net.ccbluex.liquidbounce.features.module.modules.combat.killaura.ModuleKillAura
import net.ccbluex.liquidbounce.features.module.modules.combat.killaura.features.KillAuraFailSwing
import net.ccbluex.liquidbounce.gametest.harness.configure
import net.ccbluex.liquidbounce.gametest.harness.enable
import net.ccbluex.liquidbounce.gametest.health
import net.ccbluex.liquidbounce.gametest.restoring
import net.minecraft.client.KeyMapping
import net.minecraft.client.Options
import net.minecraft.world.entity.monster.zombie.Husk
import java.util.Random
import java.util.function.Function

private const val HUSK_HEALTH = 1024f

class KillAuraAimGameTest : ServerGameTest(fight@{
    if (Anticheat.INTAVE !in anticheats) {
        return@fight
    }

    context.restoring(ModuleKillAura) {
        val husk = unique("husk")
        run("difficulty easy")
        run("effect give $playerName minecraft:resistance infinite 255 true")
        teleport(origin, yaw = 17.31f, pitch = 4.07f)
        summon(
            "minecraft:husk",
            origin.south(3),
            "{Silent:1b,PersistenceRequired:1b,Health:${HUSK_HEALTH}f,Tags:[\"$husk\"]," +
                "attributes:[{id:\"minecraft:max_health\",base:${HUSK_HEALTH}d}," +
                "{id:\"minecraft:movement_speed\",base:0.45d}]}",
        )
        awaitClient("the husk") { mc -> checkNotNull(mc.level).entitiesForRendering().any { it is Husk } }
        configure(ModuleKillAura.range, "RangeIncrease" to 0f)
        configure(KillAuraFailSwing, "Enabled" to true)
        configure(KillAuraRotationsValueGroup, "AngleSmooth" to "Human")
        enable(ModuleKillAura)

        strafe(1200)

        val damage = HUSK_HEALTH - health("@e[tag=$husk,limit=1]")
        check(damage >= 30) { "the husk only lost $damage health in a minute" }
        val flags = server.console.filter { it.report == ServerReport.FLAG && it.message.startsWith("killaura") }
        check(flags.size <= 1) { "the aim was flagged: $flags" }
    }
}) {
    override val violationLevel get() = 15
}

private fun GameTestScope.strafe(ticks: Int) {
    val random = Random(26L)
    var left = ticks
    while (left > 0) {
        val isLeft = random.nextBoolean()
        val side = Function<Options, KeyMapping> { if (isLeft) it.keyLeft else it.keyRight }
        val leg = minOf(left, 5 + random.nextInt(20))
        input.holdKey(side)
        ticks(leg)
        input.releaseKey(side)
        left -= leg
    }
}
