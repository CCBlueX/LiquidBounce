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
package net.ccbluex.liquidbounce.features.module.modules.movement

import net.ccbluex.agent.simulation.SimulatedInput
import net.ccbluex.agent.simulation.SimulatedPlayer
import net.ccbluex.agent.v26_3.toAgent
import net.ccbluex.liquidbounce.config.types.group.Mode
import net.ccbluex.liquidbounce.config.types.group.ModeValueGroup
import net.ccbluex.liquidbounce.config.types.list.Tagged
import net.ccbluex.liquidbounce.event.events.MovementInputEvent
import net.ccbluex.liquidbounce.event.events.PlayerSafeWalkEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.features.module.modules.render.debug.debugParameter
import net.ccbluex.liquidbounce.utils.entity.fromClientPlayer
import net.ccbluex.liquidbounce.utils.entity.wouldBeCloseToFallOff
import net.ccbluex.liquidbounce.utils.kotlin.EventPriorityConvention
import net.ccbluex.liquidbounce.utils.movement.DirectionalInput
import kotlin.random.Random

/**
 * SafeWalk module
 *
 * Prevents you from falling down as if you were sneaking.
 */
object ModuleSafeWalk : ClientModule("SafeWalk", ModuleCategories.MOVEMENT) {

    @Suppress("UnusedPrivateProperty")
    private val modes = choices("Mode", 1) { safeWalkChoices(it) } // Default safe mode

    fun safeWalkChoices(mode: ModeValueGroup<Mode>, edge: Edge = object : Edge {}): Array<Mode> =
        arrayOf(Legit(mode, edge), Blatant(mode, edge))

    interface Edge {

        val placements: Int
            get() = 0

        fun missesPlacement(input: DirectionalInput) = true

        fun canJump(input: DirectionalInput) = false

    }

    fun leavesBlock(input: DirectionalInput, margin: Double = 0.05, ticks: Int = 1): Boolean {
        val simulation = SimulatedPlayer.fromClientPlayer(
            SimulatedInput(input.toInput(sprint = player.isSprinting).toAgent())
        )
        return (1..ticks).any {
            simulation.tick()
            simulation.hasBackedOffEdge || player.wouldBeCloseToFallOff(simulation.position(), margin)
        }
    }

    class Legit(
        override val parent: ModeValueGroup<Mode>,
        private val edge: Edge,
    ) : Mode("Legit", listOf("Sneak", "OnEdge", "Simulate", "None")) {

        private enum class Action(override val tag: String) : Tagged {
            JUMP("Jump"),
            SNEAK("Sneak"),

            STOP_INPUT("StopInput"),
            BACKWARDS("Backwards"),
        }

        private val actions by multiEnumChoice("Actions", Action.JUMP, canBeNone = false)
        private val sneakTime by intRange("SneakTime", 1..1, 1..10, suffix = "ticks")
        private val early = modes(this, "Early") { arrayOf(Never(it), ByChance(it), ByCount(it)) }
        private var sneakTicks = 0
        private var isAtEdge = false
        private var isEarly = false

        val isSneakingEarly
            get() = running && isEarly && actions.singleOrNull() == Action.SNEAK && player.onGround() &&
                leavesBlock(DirectionalInput(player.input))

        override fun enable() {
            isEarly = early.activeMode.isDue(edge.placements)
            super.enable()
        }

        override fun disable() {
            sneakTicks = 0
            isAtEdge = false
            super.disable()
        }

        @Suppress("unused")
        private val inputHandler = handler<MovementInputEvent>(
            priority = EventPriorityConvention.SAFETY_FEATURE
        ) { event ->
            val action = action(event)
            debugParameter("Action") { action?.tag ?: "None" }
            when (action) {
                Action.JUMP -> event.jump = true
                Action.SNEAK -> event.sneak = true
                Action.STOP_INPUT -> event.directionalInput = DirectionalInput.NONE
                Action.BACKWARDS -> event.directionalInput = event.directionalInput.invert()
                null -> {}
            }
        }

        private fun action(event: MovementInputEvent): Action? {
            if (sneakTicks > 0) {
                sneakTicks--
                return Action.SNEAK
            }

            val input = event.directionalInput
            if (!player.onGround() || event.jump || !input.isMoving || !leavesBlock(input)) {
                if (isAtEdge) {
                    isAtEdge = false
                    isEarly = early.activeMode.isDue(edge.placements)
                }
                return null
            }
            isAtEdge = true

            val isMissed = edge.missesPlacement(input)
            if (!isMissed && !isEarly) {
                return null
            }

            val wanted = actions.random()
            val action = when {
                wanted != Action.JUMP || edge.canJump(input) -> wanted
                !isMissed || !leavesBlock(input, margin = 0.02) -> null
                leavesBlock(DirectionalInput.NONE) -> Action.SNEAK
                else -> Action.STOP_INPUT
            }
            if (action == Action.SNEAK) {
                sneakTicks = sneakTime.random() - 1
            }
            return action
        }

    }

    private abstract class Early(name: String, final override val parent: ModeValueGroup<*>) : Mode(name) {
        abstract fun isDue(placements: Int): Boolean
    }

    private class Never(parent: ModeValueGroup<*>) : Early("Off", parent) {
        override fun isDue(placements: Int) = false
    }

    private class ByChance(parent: ModeValueGroup<*>) : Early("Random", parent) {

        private val chance by float("Chance", 50f, 0f..100f, "%")

        override fun isDue(placements: Int) = Random.nextFloat() * 100f < chance

    }

    private class ByCount(parent: ModeValueGroup<*>) : Early("Count", parent) {

        private val blocks by int("Blocks", 1, 1..10)
        private var last = 0

        override fun isDue(placements: Int): Boolean {
            if (placements - last in 0 until blocks) {
                return false
            }
            last = placements
            return true
        }

    }

    private class Blatant(
        override val parent: ModeValueGroup<Mode>,
        private val edge: Edge,
    ) : Mode("Blatant", listOf("Safe")) {

        private var isStopping = true

        @Suppress("unused")
        private val inputHandler = handler<MovementInputEvent>(
            priority = EventPriorityConvention.SAFETY_FEATURE
        ) { event ->
            val input = event.directionalInput
            isStopping = !player.onGround() || !leavesBlock(input) || edge.missesPlacement(input)
            debugParameter("Action") { if (isStopping) "Stop" else "None" }
        }

        @Suppress("unused")
        val safeWalkHandler = handler<PlayerSafeWalkEvent> { event ->
            event.isSafeWalk = isStopping
        }

    }

}
