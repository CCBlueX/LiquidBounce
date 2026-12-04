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
import net.ccbluex.liquidbounce.utils.entity.isCloseToEdge
import net.ccbluex.liquidbounce.utils.entity.wouldBeCloseToFallOff
import net.ccbluex.liquidbounce.utils.kotlin.EventPriorityConvention
import net.ccbluex.liquidbounce.utils.movement.DirectionalInput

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

        val hasActions: Boolean
            get() = true

        val shouldSneak: Boolean
            get() = false

        fun shouldStop(input: DirectionalInput) = true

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
        private val eagle by boolean("Eagle", false)
        private var sneakTicks = 0
        private var wasClose = false

        val isEagling
            get() = running && eagle && player.onGround() && leavesBlock(DirectionalInput(player.input))

        override fun disable() {
            sneakTicks = 0
            wasClose = false
            super.disable()
        }

        @Suppress("unused")
        private val inputHandler = handler<MovementInputEvent>(
            priority = EventPriorityConvention.SAFETY_FEATURE
        ) { event ->
            val action = action(event)
            when (action) {
                Action.JUMP -> event.jump = true
                Action.SNEAK -> event.sneak = true
                Action.STOP_INPUT -> event.directionalInput = DirectionalInput.NONE
                Action.BACKWARDS -> event.directionalInput = event.directionalInput.invert()
                null -> {}
            }

            val input = event.directionalInput
            val isClose = !edge.hasActions && player.onGround() && !event.jump && edge.shouldStop(input) &&
                player.isCloseToEdge(input)
            if (isClose || wasClose) {
                event.sneak = true
            }
            wasClose = isClose
            debugParameter("Action") { action?.tag ?: if (event.sneak) Action.SNEAK.tag else "None" }
        }

        private fun action(event: MovementInputEvent): Action? {
            if (sneakTicks > 0) {
                sneakTicks--
                return Action.SNEAK
            }

            val input = event.directionalInput
            if (!player.onGround() || event.jump || !input.isMoving || !leavesBlock(input)) {
                return null
            }
            if (!eagle && !(edge.hasActions && edge.shouldStop(input))) {
                return null
            }

            val wanted = if (eagle || edge.shouldSneak) Action.SNEAK else actions.random()
            val action = when {
                wanted != Action.JUMP || edge.canJump(input) -> wanted
                !leavesBlock(input, margin = 0.02) -> null
                leavesBlock(DirectionalInput.NONE) -> Action.SNEAK
                else -> Action.STOP_INPUT
            }
            if (action == Action.SNEAK) {
                sneakTicks = sneakTime.random() - 1
            }
            return action
        }

    }

    private class Blatant(
        override val parent: ModeValueGroup<Mode>,
        private val edge: Edge,
    ) : Mode("Blatant", listOf("Safe")) {

        @Suppress("unused")
        val safeWalkHandler = handler<PlayerSafeWalkEvent> { event ->
            event.isSafeWalk = edge.shouldStop(DirectionalInput(player.input))
            debugParameter("Action") { if (event.isSafeWalk) "Stop" else "None" }
        }

    }

}
