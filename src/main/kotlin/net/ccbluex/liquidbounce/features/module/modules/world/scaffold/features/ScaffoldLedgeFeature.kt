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
package net.ccbluex.liquidbounce.features.module.modules.world.scaffold.features

import net.ccbluex.agent.simulation.SimulatedInput
import net.ccbluex.agent.simulation.SimulatedPlayer
import net.ccbluex.agent.v26_3.toAgent
import net.ccbluex.liquidbounce.config.types.group.ValueGroup
import net.ccbluex.liquidbounce.config.types.list.Tagged
import net.ccbluex.liquidbounce.event.EventListener
import net.ccbluex.liquidbounce.event.events.MovementInputEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.modules.render.debug.debugParameter
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.ModuleScaffold
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.bridging.ScaffoldBridging
import net.ccbluex.liquidbounce.utils.client.player
import net.ccbluex.liquidbounce.utils.entity.fromClientPlayer
import net.ccbluex.liquidbounce.utils.entity.wouldBeCloseToFallOff
import net.ccbluex.liquidbounce.utils.kotlin.EventPriorityConvention
import net.ccbluex.liquidbounce.utils.movement.DirectionalInput

internal class ScaffoldLedgeFeature(private val bridging: ScaffoldBridging) : ValueGroup("Ledge"), EventListener {

    private enum class Action(override val tag: String) : Tagged {
        JUMP("Jump"),
        SNEAK("Sneak"),

        STOP_INPUT("StopInput"),
        BACKWARDS("Backwards"),
    }

    private val actions by multiEnumChoice("Actions", Action.JUMP, canBeNone = false)

    private val sneakBelowBlocks by int("SneakBelowBlocks", 3, 0..10)
    private val sneakTime by intRange("SneakTime", 1..1, 1..10, suffix = "ticks")
    private var sneakTicks = 0

    override fun parent() = bridging

    fun reset() {
        sneakTicks = 0
    }

    @Suppress("unused")
    private val inputHandler = handler<MovementInputEvent>(priority = EventPriorityConvention.SAFETY_FEATURE) { event ->
        if (sneakTicks > 0) {
            sneakTicks--
            event.sneak = true
            return@handler
        }

        if (!player.onGround() || event.jump || !event.directionalInput.isMoving) {
            return@handler
        }
        if (!leavesBlock(event.directionalInput) || !ModuleScaffold.shouldStopAtEdge(event.directionalInput)) {
            return@handler
        }

        val wanted = if (ModuleScaffold.isLiningUp() || ModuleScaffold.blockCount < sneakBelowBlocks) {
            Action.SNEAK
        } else {
            actions.random()
        }
        val action = when {
            wanted != Action.JUMP || ModuleScaffold.canJumpAtEdge(event.directionalInput) -> wanted
            !leavesBlock(event.directionalInput, margin = 0.02) -> return@handler
            leavesBlock(DirectionalInput.NONE) -> Action.SNEAK
            else -> Action.STOP_INPUT
        }
        debugParameter("Action") { action }
        when (action) {
            Action.JUMP -> event.jump = true
            Action.SNEAK -> {
                event.sneak = true
                sneakTicks = sneakTime.random() - 1
            }
            Action.STOP_INPUT -> event.directionalInput = DirectionalInput.NONE
            Action.BACKWARDS -> event.directionalInput = event.directionalInput.invert()
        }
    }

    private fun leavesBlock(input: DirectionalInput, margin: Double = 0.05): Boolean {
        val simulation = SimulatedPlayer.fromClientPlayer(
            SimulatedInput(input.toInput(sprint = player.isSprinting).toAgent())
        )
        simulation.tick()
        return simulation.hasBackedOffEdge || player.wouldBeCloseToFallOff(simulation.position(), margin)
    }

}
