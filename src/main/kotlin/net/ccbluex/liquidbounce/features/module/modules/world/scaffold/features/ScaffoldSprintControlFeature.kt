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

import net.ccbluex.liquidbounce.config.types.group.ToggleableValueGroup
import net.ccbluex.liquidbounce.config.types.list.Tagged
import net.ccbluex.liquidbounce.event.events.GameTickEvent
import net.ccbluex.liquidbounce.event.events.SprintEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.ModuleScaffold
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.techniques.ScaffoldExpandTechnique
import net.ccbluex.liquidbounce.utils.client.isBedrockConnection
import net.ccbluex.liquidbounce.utils.kotlin.EventPriorityConvention
import net.ccbluex.liquidbounce.utils.movement.DirectionalInput

object ScaffoldSprintControlFeature : ToggleableValueGroup(ModuleScaffold, "SprintControl", false) {

    private val clientMode by enumChoice("Client", SprintMode.DO_NOT_CHANGE)
    private val serverMode by enumChoice("Server", SprintMode.DO_NOT_CHANGE)
    private val bdsSprint by boolean("BDSSprint", false)

    private enum class SprintMode(override val tag: String) : Tagged {

        /**
         * This can be used to not change the sprint state.
         */
        DO_NOT_CHANGE("DoNotChange"),

        /**
         * This can be used to force sprinting on Scaffold,
         * while not allowing to sprint omnidirectional
         * when Scaffold is not active.
         */
        FORCE_SPRINT("ForceSprint"),

        /**
         * This can be used to disable sprinting on Scaffold,
         * while still allowing to sprint omnidirectional
         * when Scaffold is not active.
         */
        FORCE_NO_SPRINT("ForceNoSprint"),

        /**
         * This mode will stop sprinting on place.
         */
        NO_SPRINT_ON_PLACE("NoSprintOnPlace"),

        /**
         * This mod will stop sprinting when the player is
         * grounded.
         */
        NO_SPRINT_ON_GROUND("NoSprintOnGround"),

    }

    private var wasPlaced = false

    private val usesBdsSprint: Boolean
        get() = bdsSprint && ModuleScaffold.technique.activeMode == ScaffoldExpandTechnique && isBedrockConnection

    /**
     * We want to sprint omnidirectional because we are walking
     * backwards or sideways to place blocks.
     */
    val allowOmnidirectionalSprint
        get() = running && clientMode == SprintMode.FORCE_SPRINT && !usesBdsSprint

    @Suppress("unused")
    private val gameTickHandler = handler<GameTickEvent>(
        priority = EventPriorityConvention.FIRST_PRIORITY
    ) {
        // Reset the placed state
        if (wasPlaced) {
            wasPlaced = false
        }
    }

    @Suppress("unused")
    private val sprintHandler = handler<SprintEvent>(
        priority = EventPriorityConvention.MODEL_STATE
    ) { event ->
        val useBdsSprint = usesBdsSprint

        if (event.source != SprintEvent.Source.NETWORK) {
            event.sprint = sprintInput(event, clientMode, useBdsSprint)
        }

        // On Bedrock, local movement determines the sprint transitions for Expand.
        if (!useBdsSprint && event.source != SprintEvent.Source.MOVEMENT_TICK) {
            event.sprint = sprintInput(event, serverMode)
        }
    }

    private fun sprintInput(
        event: SprintEvent,
        mode: SprintMode,
        useBdsSprint: Boolean = false,
    ): Boolean = when (mode) {
        SprintMode.DO_NOT_CHANGE -> event.sprint
        SprintMode.FORCE_SPRINT -> if (useBdsSprint) {
            val isInput = event.source == SprintEvent.Source.INPUT
            val direction = if (isInput) event.directionalInput else DirectionalInput(player.input.keyPresses)
            direction.forwards && !direction.backwards && (isInput || event.sprint)
        } else {
            event.directionalInput.isMoving || event.sprint
        }
        SprintMode.FORCE_NO_SPRINT -> false
        SprintMode.NO_SPRINT_ON_PLACE -> !wasPlaced && event.sprint
        SprintMode.NO_SPRINT_ON_GROUND -> !player.onGround() && (!useBdsSprint || event.sprint)
    }

    fun onBlockPlacement() {
        wasPlaced = true
    }

}
