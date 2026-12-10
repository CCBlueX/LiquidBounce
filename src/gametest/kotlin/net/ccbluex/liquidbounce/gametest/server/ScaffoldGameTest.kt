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
import net.ccbluex.liquidbounce.gametest.set
import net.ccbluex.liquidbounce.utils.aiming.RotationManager
import net.ccbluex.liquidbounce.utils.aiming.utils.RotationUtil.angleDifference
import net.ccbluex.liquidbounce.utils.client.logger
import net.ccbluex.liquidbounce.utils.math.toRadians
import net.minecraft.client.KeyMapping
import net.minecraft.client.Minecraft
import net.minecraft.client.Options
import net.minecraft.core.BlockPos
import net.minecraft.world.item.Items
import kotlin.math.cos
import kotlin.math.hypot

class ScaffoldGameTest : ServerGameTest(TestWorld.VOID, {
    val saved = client { ConfigSystem.serializeValueGroup(ModuleScaffold) }
    val runs = buildList {
        for (bridging in listOf("Backward", "GodBridge", "Breezily")) {
            COURSES.forEach { course -> add(Row(bridging, "Human", course)) }
        }
        COURSES.forEach { course -> add(Row("GodBridge", "Human", course, action = "Sneak")) }
        if (anticheats.none { it == Anticheat.INTAVE }) {
            COURSES.take(2).forEach { course -> add(Row("Telly", "Human", course)) }
        }
        add(Row("Backward", "Human", JUMPING))
        add(Row("GodBridge", "Human", JUMPING))
        if (anticheats.none { it == Anticheat.INTAVE || it == Anticheat.MX }) {
            for (bridging in listOf("Backward", "GodBridge", "Breezily", "Telly")) {
                CONSTANT_COURSES.forEach { course -> add(Row(bridging, "Constant", course)) }
            }
            CONSTANT_COURSES.forEach { course -> add(Row("GodBridge", "Constant", course, action = "Sneak")) }
            add(Row("Backward", "Constant", JUMPING))
            add(Row("Andromeda", "Constant", CEILING_COURSES.first()))
        }
        CEILING_COURSES.forEach { course -> add(Row("Andromeda", "Human", course)) }
    }

    val failed = mutableListOf<String>()
    val built = HashMap<Course, Int>()
    try {
        for (row in runs) {
            val walk = built[row.course] ?: 0
            val run = bridge(row, walk)
            built[row.course] = walk + run.placed
            logger.info("[Scaffold] $run")
            if (run.fell || run.placed < row.course.blocks) {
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
    val name: String,
    val start: BlockPos,
    val yaw: Float,
    val blocks: Int,
    val keys: (Options) -> List<KeyMapping>,
    val turnAt: Int = -1,
    val turnTo: Float = 0f,
    val stopAt: Int = -1,
    val hasCeiling: Boolean = false,
)

private val COURSES = listOf(
    Course("Straight", BlockPos(4, 64, 0), -90f, 14, { listOf(it.keyUp, it.keySprint) }),
    Course("Diagonal", BlockPos(4, 64, 4), -45f, 14, { listOf(it.keyUp, it.keySprint) }),
    Course("Backwards", BlockPos(-4, 64, 0), -90f, 12, { listOf(it.keyDown) }),
    Course("Sideways", BlockPos(0, 64, 4), -90f, 12, { listOf(it.keyRight) }),
    Course("Corner", BlockPos(0, 64, -4), 180f, 16, { listOf(it.keyUp, it.keySprint) }, turnAt = 8, turnTo = -90f),
    Course("StopAndGo", BlockPos(-4, 64, 4), 0f, 12, { listOf(it.keyUp, it.keySprint) }, stopAt = 6),
)

private val JUMPING = Course("Jumping", BlockPos(-4, 64, -3), 90f, 12, { listOf(it.keyUp, it.keySprint, it.keyJump) })

private val CONSTANT_COURSES = listOf(
    Course("Straight", BlockPos(-4, 64, 2), 90f, 14, { listOf(it.keyUp, it.keySprint) }),
    Course("Diagonal", BlockPos(-4, 64, -4), 135f, 14, { listOf(it.keyUp, it.keySprint) }),
)

private val CEILING_COURSES = listOf(
    Course("Straight", BlockPos(0, 80, 0), -90f, 16, { listOf(it.keyUp, it.keySprint) }, hasCeiling = true),
    Course("Diagonal", BlockPos(0, 80, 4), -45f, 16, { listOf(it.keyUp, it.keySprint) }, hasCeiling = true),
)

private class Row(val bridging: String, val aim: String, val course: Course, val action: String = "Jump")

private class Run(private val row: Row, private val stack: Int) {
    private val course = row.course
    var placed = 0
    var fell = false
    var turned = 0.0
    private var last = RotationManager.serverRotation
    private var stoppedAt = -1

    fun tick(mc: Minecraft, tick: Int): Boolean {
        val player = checkNotNull(mc.player)
        val now = stack - player.inventory.countItem(Items.OAK_PLANKS)
        if (now > placed) {
            placed = now
            if (placed == course.turnAt) {
                player.yRot = course.turnTo
            }
            if (placed == course.stopAt && stoppedAt < 0) {
                course.keys(mc.options).forEach { key -> key.isDown = false }
                stoppedAt = tick
            }
        }
        if (stoppedAt >= 0 && tick == stoppedAt + 40) {
            course.keys(mc.options).forEach { key -> key.isDown = true }
        }
        if (mc.options.keyJump !in course.keys(mc.options)) {
            mc.options.keyJump.isDown = player.horizontalCollision && player.onGround()
        }

        val sent = RotationManager.serverRotation
        val yaw = angleDifference(sent.yaw, last.yaw) * cos(sent.pitch.toDouble().toRadians())
        turned += hypot(yaw, (sent.pitch - last.pitch).toDouble())
        last = sent

        fell = player.y < course.start.y - 0.5
        return fell || placed >= course.blocks
    }

    override fun toString() = "${row.bridging.padEnd(9)} ${row.aim.padEnd(8)} ${course.name.padEnd(9)} " +
        "placed %2d/%2d, %.1f degrees a block".format(placed, course.blocks, turned / maxOf(placed, 1)) +
        (if (row.action == "Jump") "" else ", ${row.action}") + if (fell) ", fell" else ""
}

private fun GameTestScope.toStart(course: Course) {
    fill(course.start.offset(-1, 0, -1), course.start.offset(1, 2, 1), "minecraft:air")
    if (course.hasCeiling) {
        val blocks = listOf(course.start.below(), course.start.above(2))
        blocks.forEach { setBlock(it, "minecraft:oak_planks") }
        awaitClient("the start blocks") { client -> blocks.none { checkNotNull(client.level).getBlockState(it).isAir } }
    }
    travel(course.start, yaw = course.yaw)
}

private fun GameTestScope.bridge(row: Row, walk: Int): Run {
    val course = row.course
    give("minecraft:oak_planks", 64)
    awaitClient("the blocks") { checkNotNull(it.player).inventory.countItem(Items.OAK_PLANKS) >= 64 }
    toStart(course)
    ticks(10)
    val run = client {
        ModuleScaffold.set("Bridging", row.bridging)
        ModuleScaffold.set("Rotations/Aim", row.aim)
        ModuleScaffold.set("SafeWalk/Legit/Actions", row.action)
        ModuleScaffold.set("Rotations/WaitForServer", (Anticheat.GRIM in anticheats).toString())
        ModuleScaffold.enabled = true
        course.keys(it.options).forEach { key -> key.isDown = true }
        Run(row, checkNotNull(it.player).inventory.countItem(Items.OAK_PLANKS))
    }

    try {
        for (tick in 0 until 500 + walk * 5) {
            ticks(1)
            if (client { run.tick(it, tick) }) {
                break
            }
        }
    } finally {
        client {
            course.keys(it.options).forEach { key -> key.isDown = false }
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
