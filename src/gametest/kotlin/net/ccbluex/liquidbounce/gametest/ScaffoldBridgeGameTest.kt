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

import net.ccbluex.gametest.harness.ClientGameTest
import net.ccbluex.liquidbounce.features.module.ModuleManager
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.ModuleScaffold
import net.ccbluex.liquidbounce.injection.mixins.minecraft.gui.MixinChatComponentAccessor
import net.ccbluex.liquidbounce.utils.aiming.RotationManager
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.aiming.utils.RotationUtil.angleDifference
import net.ccbluex.liquidbounce.utils.client.logger
import net.ccbluex.liquidbounce.utils.math.toRadians
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext
import net.minecraft.SharedConstants
import net.minecraft.client.Minecraft
import net.minecraft.core.BlockPos
import net.minecraft.world.item.Items
import kotlin.math.cos
import kotlin.math.hypot

private const val BRIDGE_Y = 120
private const val BLOCKS = 20
private const val STACK = 64
private const val SETTLE_TICKS = 10
private const val SETTLE_TIMEOUT_TICKS = 200

class ScaffoldBridgeGameTest : ClientGameTest(ScaffoldBridge::test)

private object ScaffoldBridge {

    private enum class Course(
        val x: Double,
        val z: Double,
        val yaw: Float,
        val jumps: Boolean = false,
        val walks: Boolean = true,
        val blocks: Int = BLOCKS,
    ) {
        STRAIGHT(0.5, 0.5, -90f),
        DIAGONAL(0.5, 0.5, -45f),

        OFFSET(0.3, 0.7, -50f),
        JUMPING(0.5, 0.5, -90f, jumps = true),
        TOWER(0.5, 0.5, -90f, jumps = true, walks = false, blocks = 8),
    }

    private val DEFAULTS = mapOf(
        "SafeWalk" to "Legit",
        "SafeWalk/Legit/Actions" to "Jump",
        "SafeWalk/Legit/Early" to "Off",
        "Rotations/AfterPlace" to "PreAim",
        "Rotations/WaitForServer" to "false",
        "AutoBlock/Always" to "false",
        "Clicker/Technique" to "Constant",
        "Bridging/Telly/Straight" to "0",
    )

    private val BLATANT = mapOf("SafeWalk" to "Blatant")
    private val SNEAK = mapOf("SafeWalk/Legit/Actions" to "Sneak")
    private val RESET = mapOf("Rotations/AfterPlace" to "Reset")
    private val WAITING = mapOf("Rotations/WaitForServer" to "true")
    private val RANDOM = mapOf("SafeWalk/Legit/Early" to "Random")
    private val COUNT = mapOf("SafeWalk/Legit/Early" to "Count", "SafeWalk/Legit/Early/Count/Blocks" to "2")

    private val REPORTED = mapOf(
        "Bridging/Telly/Straight" to "1",
        "Clicker/Technique" to "Human",
        "Clicker/CPS" to "20..20",
        "AutoBlock/Always" to "true",
    )

    private val REPORTED_MODULES = listOf(
        "Sprint", "FastPlace", "FakeLag", "SnapTap", "Clutch", "Velocity", "NoPush", "InventoryMove", "NoRotateSet",
        "Criticals",
    )

    private val EFFECTS = listOf(
        mapOf("speed" to 0),
        mapOf("speed" to 1),
        mapOf("jump_boost" to 4),
        mapOf("speed" to 1, "jump_boost" to 4),
    )

    private val RUNS = buildList {
        val modes = listOf("Backward", "GodBridge", "Breezily", "Telly")
        for (bridging in modes) {
            for (aim in listOf("Constant", "Human")) {
                Course.entries.mapTo(this) { Run(bridging, aim, it) }
            }
        }
        Course.entries.mapTo(this) { Run("Forward", "Constant", it) }

        for (bridging in modes) {
            Course.entries.mapTo(this) { Run(bridging, "Constant", it, BLATANT) }
        }
        for (bridging in listOf("Backward", "GodBridge", "Breezily")) {
            Course.entries.mapTo(this) { Run(bridging, "Human", it, BLATANT) }
        }
        add(Run("Forward", "Constant", Course.STRAIGHT, BLATANT))
        add(Run("Forward", "Constant", Course.DIAGONAL, BLATANT))

        for (aim in listOf("Constant", "Human")) {
            Course.entries.mapTo(this) { Run("GodBridge", aim, it, SNEAK) }
        }
        for (early in listOf(RANDOM, COUNT)) {
            for (course in listOf(Course.STRAIGHT, Course.DIAGONAL)) {
                add(Run("GodBridge", "Constant", course, early))
                add(Run("GodBridge", "Constant", course, early + SNEAK))
                add(Run("Backward", "Constant", course, early + SNEAK))
            }
        }

        for (course in listOf(Course.STRAIGHT, Course.DIAGONAL, Course.OFFSET)) {
            add(Run("Telly", "Constant", course, REPORTED, REPORTED_MODULES))
        }
        add(Run("Telly", "Constant", Course.STRAIGHT, REPORTED, REPORTED_MODULES, isSprinting = false))
        for (aim in listOf("Constant", "Human")) {
            add(Run("Telly", aim, Course.STRAIGHT, hasFloor = true))
            add(Run("Telly", aim, Course.DIAGONAL, hasFloor = true))
            add(Run("Telly", aim, Course.STRAIGHT, mapOf("SameY" to "Off"), hasFloor = true))
        }
        add(Run("Telly", "Constant", Course.STRAIGHT, REPORTED, REPORTED_MODULES, hasFloor = true))
        for (aim in listOf("Constant", "Human")) {
            add(Run("Telly", aim, Course.DIAGONAL, mapOf("SameY" to "Off")))
        }

        for (effects in EFFECTS) {
            for (bridging in modes) {
                add(Run(bridging, "Constant", Course.STRAIGHT, effects = effects))
                add(Run(bridging, "Human", Course.DIAGONAL, effects = effects))
            }
            add(Run("Forward", "Constant", Course.DIAGONAL, effects = effects))
        }

        for (bridging in modes) {
            add(Run(bridging, "Human", Course.STRAIGHT, RESET))
            add(Run(bridging, "Constant", Course.DIAGONAL, RESET))
        }
        add(Run("Backward", "Constant", Course.STRAIGHT, RESET))

        val holding = mapOf("AutoBlock/Always" to "true")
        add(Run("Backward", "Constant", Course.STRAIGHT, holding))
        add(Run("Backward", "Constant", Course.TOWER, holding))

        for (aim in listOf("Constant", "Human")) {
            add(Run("Andromeda", aim, Course.STRAIGHT, hasCeiling = true))
            add(Run("Andromeda", aim, Course.DIAGONAL, hasCeiling = true))
        }
        add(Run("Andromeda", "Constant", Course.STRAIGHT))
        EFFECTS.mapTo(this) { Run("Andromeda", "Constant", Course.STRAIGHT, hasCeiling = true, effects = it) }
        add(Run("Andromeda", "Human", Course.STRAIGHT, hasCeiling = true, effects = EFFECTS.last()))

        for (aim in listOf("Constant", "Human")) {
            add(Run("Telly", aim, Course.STRAIGHT, WAITING))
            add(Run("Telly", aim, Course.DIAGONAL, WAITING))
            add(Run("Andromeda", aim, Course.DIAGONAL, WAITING, hasCeiling = true))
        }
        add(Run("Backward", "Human", Course.DIAGONAL, WAITING))
        add(Run("GodBridge", "Human", Course.STRAIGHT, WAITING))
    }

    private class Run(
        val bridging: String,
        val aim: String,
        val course: Course,
        val settings: Map<String, String> = emptyMap(),
        val modules: List<String> = emptyList(),
        val isSprinting: Boolean = true,
        val hasCeiling: Boolean = false,
        val hasFloor: Boolean = false,
        val effects: Map<String, Int> = emptyMap(),
    ) {
        var placed = 0
        var firstTick = -1
        var lastTick = -1
        var waits = 0
        var sneaks = 0
        var jumps = 0
        var wasOnGround = true
        var fellAt: String? = null
        var turned = 0.0
        var sent: Rotation? = null
        var isSecondAttempt = false
        var floor = 0
        var ceiling = 0
        var wasWarned = false

        val blocksPerSecond
            get() = if (lastTick > firstTick) {
                (placed - 1) * SharedConstants.TICKS_PER_SECOND.toDouble() / (lastTick - firstTick)
            } else {
                0.0
            }

        val degreesPerBlock
            get() = turned / maxOf(placed, 1)

        val isBuilt
            get() = when {
                bridging != "Andromeda" -> true
                hasCeiling -> !wasWarned && minOf(floor, ceiling) >= placed / 3 && (aim != "Constant" || jumps > 0)
                else -> wasWarned && ceiling == 0
            }

        val name
            get() = (listOf(bridging, aim) + settings.map { "${it.key}=${it.value}" } +
                effects.map { "${it.key} ${it.value + 1}" }).joinToString(" ")

        fun again() = Run(bridging, aim, course, settings, modules, isSprinting, hasCeiling, hasFloor, effects)
            .also { it.isSecondAttempt = true }

        override fun toString() = "${bridging.padEnd(9)} ${aim.padEnd(8)} ${course.name.padEnd(8)} " +
            "placed $placed, %.2f blocks/s, waits $waits, sneaks $sneaks, jumps $jumps, %.1f degrees a block".format(
                blocksPerSecond, degreesPerBlock
            ) + settings.entries.joinToString("") { ", ${it.key}=${it.value}" } +
            (if (modules.isEmpty()) "" else ", with other modules") + (if (isSprinting) "" else ", no sprint key") +
            (if (hasFloor) ", ground below" else "") +
            effects.entries.joinToString("") { ", ${it.key} ${it.value + 1}" } +
            (if (bridging == "Andromeda") ", floor $floor, ceiling $ceiling, warned $wasWarned" else "") +
            (if (isSecondAttempt) ", second attempt" else "") + (fellAt?.let { ", fell at $it" } ?: "")
    }

    private fun List<Run>.blocksPerSecond() =
        sumOf { it.placed - 1 } * SharedConstants.TICKS_PER_SECOND.toDouble() / sumOf { it.lastTick - it.firstTick }

    fun test(context: ClientGameTestContext) {
        context.worldBuilder().create().use { world ->
            world.server.runCommand("gamemode survival @a")
            world.server.runCommand("gamerule minecraft:fall_damage false")
            context.waitFor({ client -> client.player?.hasInfiniteMaterials() == false }, SETTLE_TIMEOUT_TICKS)

            val runs = ArrayList<Run>()
            context.restoring(ModuleScaffold) {
                for (first in RUNS) {
                    bridge(context, world, first)
                    if (first.fellAt != null) {
                        logger.info("[ScaffoldBridge] first attempt $first")
                    }
                    runs += if (first.fellAt == null) first else first.again().also { bridge(context, world, it) }
                }
            }

            runs.forEach { logger.info("[ScaffoldBridge] $it") }
            for ((name, attempts) in runs.groupBy { it.name }) {
                logger.info(
                    "[ScaffoldBridge] total $name: %.2f blocks/s, waits %d, sneaks %d, jumps %d".format(
                        attempts.blocksPerSecond(),
                        attempts.sumOf { it.waits }, attempts.sumOf { it.sneaks }, attempts.sumOf { it.jumps },
                    )
                )
            }
            verify(runs)
        }
    }

    private fun verify(runs: List<Run>) {
        val failed = runs.filter { it.fellAt != null || it.placed < it.course.blocks }
        check(failed.isEmpty()) { "Scaffold did not bridge:\n" + failed.joinToString("\n") }
        val repeated = runs.filter { it.isSecondAttempt }
        check(repeated.size <= 2) { "Scaffold fell on the first attempt:\n" + repeated.joinToString("\n") }
        val unbuilt = runs.filterNot { it.isBuilt }
        check(unbuilt.isEmpty()) { "Andromeda missed its floor, ceiling or hint:\n" + unbuilt.joinToString("\n") }

        val walked = runs.filter { it.course.walks && it.settings.isEmpty() && it.effects.isEmpty() }
        val sneaked = walked.filter { it.bridging == "GodBridge" || it.bridging == "Breezily" }.filter {
            it.aim == "Constant" && it.sneaks > 0 ||
                it.course == Course.STRAIGHT && (it.sneaks > 2 || it.bridging == "Breezily" && it.jumps > 0)
        }
        check(sneaked.isEmpty()) { "Scaffold sneaked or jumped at edges:\n" + sneaked.joinToString("\n") }

        val backward = walked.filter { it.bridging == "Backward" && it.aim == "Constant" }
        val flicked = backward.filter { it.sneaks > 0 || it.degreesPerBlock > 15.0 }
        check(flicked.isEmpty()) { "Backward sneaked or left the next placement:\n" + flicked.joinToString("\n") }

        for (bridging in listOf("GodBridge", "Breezily", "Telly")) {
            val constant = runs.filter { it.bridging == bridging && it.aim == "Constant" && it.effects.isEmpty() }
            val legit = constant.filter { it.settings.isEmpty() }
            val blatant = constant.filter { it.settings == BLATANT }
            check(blatant.blocksPerSecond() >= legit.blocksPerSecond() * 0.9) {
                "$bridging places %.2f blocks/s with SafeWalk Blatant, %.2f with Legit".format(
                    blatant.blocksPerSecond(), legit.blocksPerSecond()
                )
            }
        }
    }

    private fun bridge(context: ClientGameTestContext, world: TestSingleplayerContext, run: Run) {
        val course = run.course
        world.server.runCommand("clear @p")
        world.server.runCommand("give @p minecraft:diamond_sword")
        world.server.runCommand("give @p minecraft:stone $STACK")
        world.server.runCommand("fill -2 ${BRIDGE_Y - 2} -2 40 ${BRIDGE_Y + 13} 40 air")
        world.server.runCommand("fill -2 ${BRIDGE_Y + 14} -2 40 ${BRIDGE_Y + 30} 40 air")
        if (run.hasFloor) {
            world.server.runCommand("fill -2 ${BRIDGE_Y - 2} -2 40 ${BRIDGE_Y - 2} 40 minecraft:grass_block")
        }
        world.server.runCommand("setblock 0 ${BRIDGE_Y - 1} 0 minecraft:stone")
        if (run.hasCeiling) {
            world.server.runCommand("setblock 0 ${BRIDGE_Y + 2} 0 minecraft:stone")
        }
        run.effects.forEach { (effect, amplifier) ->
            world.server.runCommand("effect give @p minecraft:$effect infinite $amplifier true")
        }
        world.server.runCommand("tp @p ${course.x} $BRIDGE_Y ${course.z} ${course.yaw} 0")
        context.waitFor({ client ->
            val player = checkNotNull(client.player)
            player.onGround() && player.blockPosition() == BlockPos(0, BRIDGE_Y, 0) && blocks(client) == STACK &&
                RotationManager.currentRotation == null
        }, SETTLE_TIMEOUT_TICKS)
        context.waitTicks(SETTLE_TICKS)

        context.onClient { client ->
            client.gui.hud.chat.clearMessages(false)
            ModuleScaffold.set("Bridging", run.bridging)
            ModuleScaffold.set("Rotations/Aim", run.aim)
            val sameY = mapOf("SameY" to if (run.bridging == "Telly") "On" else "Off")
            (DEFAULTS + sameY + run.settings).forEach { (path, value) -> ModuleScaffold.set(path, value) }
            run.modules.forEach { checkNotNull(ModuleManager[it]).enabled = true }
            ModuleScaffold.enabled = true
            client.options.keyUp.isDown = course.walks
            client.options.keySprint.isDown = course.walks && run.isSprinting
            client.options.keyJump.isDown = course.jumps
        }

        try {
            for (tick in 0 until 600) {
                context.waitTick()
                val done = context.fromClient { client -> sample(client, run, tick) }
                if (done) {
                    break
                }
            }
            context.onClient { client -> survey(client, run) }
        } finally {
            context.onClient { client ->
                client.options.keyUp.isDown = false
                client.options.keySprint.isDown = false
                client.options.keyJump.isDown = false
                ModuleScaffold.enabled = false
                run.modules.forEach { checkNotNull(ModuleManager[it]).enabled = false }
            }
            world.server.runCommand("effect clear @p")
        }
    }

    private fun survey(client: Minecraft, run: Run) {
        val level = checkNotNull(client.level)
        val hint = ModuleScaffold.message("andromeda.noCeiling").string
        run.wasWarned = (client.gui.hud.chat as MixinChatComponentAccessor).allMessages
            .any { hint in it.content().string }
        run.floor = BlockPos.betweenClosed(-2, BRIDGE_Y - 1, -2, 40, BRIDGE_Y - 1, 40)
            .count { !level.getBlockState(it).isAir }
        run.ceiling = BlockPos.betweenClosed(-2, BRIDGE_Y + 2, -2, 40, BRIDGE_Y + 2, 40)
            .count { !level.getBlockState(it).isAir }
    }

    private fun sample(client: Minecraft, run: Run, tick: Int): Boolean {
        val player = checkNotNull(client.player)
        val placed = STACK - blocks(client)

        val sent = RotationManager.serverRotation
        val last = run.sent ?: sent
        run.turned += hypot(
            angleDifference(sent.yaw, last.yaw) * cos(sent.pitch.toDouble().toRadians()),
            (sent.pitch - last.pitch).toDouble(),
        )
        run.sent = sent

        if (placed > run.placed) {
            if (run.firstTick < 0) {
                run.firstTick = tick
            }
            run.lastTick = tick
            run.placed = placed
        } else if (run.firstTick >= 0 && ModuleScaffold.currentTarget != null &&
            player.level().getBlockState(player.blockPosition().below()).isAir
        ) {
            run.waits++
        }

        if (run.firstTick >= 0 && player.isShiftKeyDown) {
            run.sneaks++
        }
        if (run.firstTick >= 0 && run.wasOnGround && !player.onGround() &&
            (player.deltaMovement.y > 0.2 || player.verticalCollision)
        ) {
            run.jumps++
        }
        run.wasOnGround = player.onGround()

        if (player.y < BRIDGE_Y - 0.01) {
            run.fellAt = player.position().toString()
            return true
        }

        return run.placed >= run.course.blocks
    }

    private fun blocks(client: Minecraft) = checkNotNull(client.player).inventory.countItem(Items.STONE)

}
