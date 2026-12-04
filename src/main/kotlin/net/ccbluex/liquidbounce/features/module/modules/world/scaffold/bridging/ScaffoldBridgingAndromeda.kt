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

import net.ccbluex.liquidbounce.event.events.GameTickEvent
import net.ccbluex.liquidbounce.event.events.MovementInputEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.ModuleScaffold
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.ModuleScaffold.ScaffoldRotationValueGroup
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.block.collisionShape
import net.ccbluex.liquidbounce.utils.block.stateOrEmpty
import net.ccbluex.liquidbounce.utils.client.chat
import net.ccbluex.liquidbounce.utils.client.warning
import net.ccbluex.liquidbounce.utils.entity.moving
import net.ccbluex.liquidbounce.utils.movement.DirectionalInput
import net.minecraft.world.phys.Vec3

object ScaffoldBridgingAndromeda : ScaffoldBridging("Andromeda") {

    val isBuildingCeiling: Boolean
        get() = running && !player.blockPosition().below().stateOrEmpty.isAir

    val placementPos: Vec3?
        get() = if (isBuildingCeiling) player.position() else null

    private val hasCeiling: Boolean
        get() = !player.blockPosition().above(2).collisionShape.isEmpty

    private val canSwing: Boolean
        get() = ScaffoldRotationValueGroup.calculateTicks(Rotation(0f, 80f), from = Rotation(0f, -80f)) <= 2

    private val jumpDelay by intRange("JumpDelay", 0..0, 0..20, "ticks")
    private var jumpCooldown = 0

    override fun enable() {
        jumpCooldown = 0
        if (!hasCeiling) {
            chat(warning(ModuleScaffold.message("andromeda.noCeiling")), ModuleScaffold)
        }
    }

    @Suppress("unused")
    private val tickHandler = handler<GameTickEvent> {
        if (jumpCooldown > 0) {
            jumpCooldown--
            return@handler
        }

        if (hasCeiling && player.onGround() && player.moving && canSwing) {
            jumpCooldown = jumpDelay.random()
            player.jumpFromGround()
        }
    }

    @Suppress("unused")
    private val movementInputHandler = handler<MovementInputEvent> { event ->
        val target = ModuleScaffold.currentTarget ?: return@handler
        if (player.onGround() && !hasCeiling && target.placedBlock.y > player.blockY) {
            event.directionalInput = DirectionalInput.NONE
        }
    }

}
