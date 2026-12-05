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
package net.ccbluex.liquidbounce.features.module.modules.world.scaffold.bridging

import net.ccbluex.agent.simulation.SimulatedPlayer
import net.ccbluex.liquidbounce.event.events.MovementInputEvent
import net.ccbluex.liquidbounce.event.events.PlayerAfterJumpEvent
import net.ccbluex.liquidbounce.event.events.WorldRenderEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.ModuleScaffold
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.ModuleScaffold.ScaffoldRotationValueGroup
import net.ccbluex.liquidbounce.render.FULL_BOX
import net.ccbluex.liquidbounce.render.drawBox
import net.ccbluex.liquidbounce.render.engine.type.Color4b
import net.ccbluex.liquidbounce.render.renderEnvironment
import net.ccbluex.liquidbounce.render.withPositionRelativeToCamera
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.block.collisionShape
import net.ccbluex.liquidbounce.utils.block.stateOrEmpty
import net.ccbluex.liquidbounce.utils.client.chat
import net.ccbluex.liquidbounce.utils.client.warning
import net.ccbluex.liquidbounce.utils.entity.fromClientPlayer
import net.ccbluex.liquidbounce.utils.entity.moving
import net.ccbluex.liquidbounce.utils.entity.wouldBeCloseToFallOff
import net.ccbluex.liquidbounce.utils.kotlin.EventPriorityConvention
import net.ccbluex.liquidbounce.utils.movement.DirectionalInput
import net.minecraft.world.phys.Vec3

object ScaffoldBridgingAndromeda : ScaffoldBridging("Andromeda") {

    val isBuildingCeiling: Boolean
        get() = running && hasStartedCeiling && !hasCeiling && !player.blockPosition().below().stateOrEmpty.isAir

    val placementPos: Vec3?
        get() = player.position().takeIf { isBuildingCeiling || running && !player.moving }

    override val isFacingForward: Boolean
        get() = running && ModuleScaffold.currentTarget == null

    override val canClickWhileTurning: Boolean
        get() = running

    private val hasCeiling: Boolean
        get() = !player.blockPosition().above(2).collisionShape.isEmpty

    private val canSwing: Boolean
        get() = ScaffoldRotationValueGroup.calculateTicks(Rotation(0f, 80f), from = Rotation(0f, -80f)) <= 2

    private val jumpDelay by intRange("JumpDelay", 0..0, 0..20, "ticks")
    private var nextJumpAt = 0
    private var hasStartedCeiling = false

    override fun enable() {
        nextJumpAt = 0
        hasStartedCeiling = false
        if (!hasCeiling) {
            chat(warning(ModuleScaffold.message("andromeda.noCeiling")), ModuleScaffold)
        }
    }

    @Suppress("unused")
    private val movementInputHandler = handler<MovementInputEvent>(
        priority = EventPriorityConvention.MODEL_STATE
    ) { event ->
        hasStartedCeiling = hasStartedCeiling || hasCeiling
        if (!player.onGround()) {
            return@handler
        }

        if (hasCeiling) {
            if (event.directionalInput.isMoving && canSwing && player.tickCount >= nextJumpAt &&
                landsOnFloor(event.directionalInput)
            ) {
                event.jump = true
            }
        } else if (ModuleScaffold.currentTarget?.let { it.placedBlock.y > player.blockY } == true) {
            event.directionalInput = DirectionalInput.NONE
        }
    }

    private fun landsOnFloor(input: DirectionalInput): Boolean {
        val simulation = SimulatedPlayer.fromClientPlayer(input, jump = true)
        repeat(10) {
            simulation.tick()
            if (simulation.onGround()) {
                return !player.wouldBeCloseToFallOff(simulation.position())
            }
        }
        return false
    }

    @Suppress("unused")
    private val afterJumpHandler = handler<PlayerAfterJumpEvent> {
        nextJumpAt = player.tickCount + jumpDelay.random()
    }

    @Suppress("unused")
    private val worldRenderHandler = handler<WorldRenderEvent> { event ->
        if (hasCeiling || hasStartedCeiling) {
            return@handler
        }

        event.renderEnvironment {
            withPositionRelativeToCamera(player.blockPosition().above(2)) {
                drawBox(FULL_BOX, Color4b.LIQUID_BOUNCE.with(a = 50), Color4b.LIQUID_BOUNCE.with(a = 200))
            }
        }
    }

}
