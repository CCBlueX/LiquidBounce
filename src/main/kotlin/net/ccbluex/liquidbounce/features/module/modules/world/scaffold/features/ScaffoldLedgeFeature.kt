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

/**
 * Walks over the edge as if nothing was there and only acts on the last tick before leaving it, when
 * [ModuleScaffold.shouldStopAtEdge] says the block won't go down in time: one of the [actions], picked at random, or a
 * sneak while the view still lines up. A jump waits for the tick [ModuleScaffold.canJumpAtEdge] puts a block under it:
 * the player walks on while the block still carries it, else the keys are let go for a tick, and where it would slide
 * off even so, it sneaks. A player who jumps off the edge is left alone.
 */
internal class ScaffoldLedgeFeature(private val bridging: ScaffoldBridging) : ValueGroup("Ledge"), EventListener {

    private enum class Action(override val tag: String) : Tagged {
        JUMP("Jump"),
        SNEAK("Sneak"),

        /** Lets go of the keys, the player still slides a little. */
        STOP_INPUT("StopInput"),
        BACKWARDS("Backwards"),
    }

    private val actions by multiEnumChoice("Actions", Action.JUMP, canBeNone = false)

    /** Below this many blocks a jump could leave the player in the air without one, so it sneaks. */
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
        // Just short of leaving the block counts too: the simulation is off by a little now and then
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
            // A step on the jump may have its block. Should it not, a sneak still holds on what is left of this one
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

    /** Whether a tick with [input] held takes the player off the block, or to within [margin] of leaving it. */
    private fun leavesBlock(input: DirectionalInput, margin: Double = 0.05): Boolean {
        val simulation = SimulatedPlayer.fromClientPlayer(
            SimulatedInput(input.toInput(sprint = player.isSprinting).toAgent())
        )
        simulation.tick()
        return simulation.hasBackedOffEdge || player.wouldBeCloseToFallOff(simulation.position(), margin)
    }

}
