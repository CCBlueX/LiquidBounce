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
import net.ccbluex.gametest.harness.TestWorld
import net.ccbluex.gametest.harness.action.fill
import net.ccbluex.gametest.harness.action.give
import net.ccbluex.gametest.harness.action.setBlock
import net.ccbluex.liquidbounce.config.ConfigSystem
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.ModuleScaffold
import net.ccbluex.liquidbounce.gametest.harness.configure
import net.ccbluex.liquidbounce.utils.client.logger
import net.minecraft.client.Minecraft
import net.minecraft.core.BlockPos
import net.minecraft.world.item.Items

class ScaffoldGameTest : ServerGameTest(TestWorld.VOID, {
    val saved = client { ConfigSystem.serializeValueGroup(ModuleScaffold) }
    val courses = if (anticheats.none { it == Anticheat.INTAVE || it == Anticheat.MX }) {
        COURSES
    } else {
        emptyList()
    }

    val failed = mutableListOf<String>()
    try {
        for (course in courses) {
            val run = bridge(course)
            logger.info("[Scaffold] $run")
            if (run.fell || run.placed < course.blocks) {
                failed += run.toString()
            }
        }
    } finally {
        client {
            ModuleScaffold.enabled = false
            ConfigSystem.deserializeValueGroup(ModuleScaffold, saved)
        }
    }
    check(failed.isEmpty()) { "Scaffold did not bridge:\n" + failed.joinToString("\n") }
}) {
    override val retries get() = 0
    override val violationLevel get() = 0
}

private class Course(
    val bridging: String,
    val start: BlockPos,
    val yaw: Float,
    val blocks: Int = 14,
    val hasFloor: Boolean = false,
)

private val COURSES = listOf(
    Course("Backward", BlockPos(4, 64, 0), -90f),
    Course("GodBridge", BlockPos(-4, 64, 0), 90f),
    Course("Breezily", BlockPos(0, 64, 4), 0f),
    Course("Telly", BlockPos(0, 64, -4), 180f),
    Course("Andromeda", BlockPos(0, 80, 0), -90f, blocks = 16, hasFloor = true),
)

private class Run(private val course: Course, private val stack: Int) {
    var placed = 0
    var fell = false

    fun tick(mc: Minecraft): Boolean {
        val player = checkNotNull(mc.player)
        placed = maxOf(placed, stack - player.inventory.countItem(Items.OAK_PLANKS))
        mc.options.keyJump.isDown = player.horizontalCollision && player.onGround()
        fell = player.y < course.start.y - 0.5
        return fell || placed >= course.blocks
    }

    override fun toString() = "${course.bridging.padEnd(9)} placed %2d/%2d".format(placed, course.blocks) +
        if (fell) ", fell" else ""
}

private fun GameTestScope.toStart(course: Course) {
    fill(course.start.offset(-1, 0, -1), course.start.offset(1, 2, 1), "minecraft:air")
    if (course.hasFloor) {
        val floor = course.start.below()
        setBlock(floor, "minecraft:oak_planks")
        awaitClient("the start block") { client -> !checkNotNull(client.level).getBlockState(floor).isAir }
    }
    travel(course.start, yaw = course.yaw)
}

private fun GameTestScope.bridge(course: Course): Run {
    give("minecraft:oak_planks", 64)
    awaitClient("the blocks") { checkNotNull(it.player).inventory.countItem(Items.OAK_PLANKS) >= 64 }
    toStart(course)
    ticks(10)
    configure(ModuleScaffold, "Bridging" to course.bridging)
    configure(ModuleScaffold.ScaffoldRotationValueGroup, "WaitForServer" to (Anticheat.GRIM in anticheats))
    val run = client {
        ModuleScaffold.enabled = true
        it.options.keyUp.isDown = true
        it.options.keySprint.isDown = true
        Run(course, checkNotNull(it.player).inventory.countItem(Items.OAK_PLANKS))
    }

    try {
        for (tick in 0 until 500) {
            ticks(1)
            if (client { run.tick(it) }) {
                break
            }
        }
    } finally {
        client {
            it.options.keyUp.isDown = false
            it.options.keySprint.isDown = false
            it.options.keyJump.isDown = false
            ModuleScaffold.enabled = false
        }
    }
    if (run.fell) {
        toStart(course)
    }
    ticks(20)
    return run
}
