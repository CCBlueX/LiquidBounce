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

import net.ccbluex.agent.simulation.SimulatedInput
import net.ccbluex.agent.simulation.SimulatedPlayer
import net.ccbluex.agent.v26_3.toAgent
import net.ccbluex.liquidbounce.config.types.list.Tagged
import net.ccbluex.liquidbounce.event.events.GameTickEvent
import net.ccbluex.liquidbounce.event.events.MovementInputEvent
import net.ccbluex.liquidbounce.event.events.PlayerAfterJumpEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.ModuleScaffold
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.ModuleScaffold.ScaffoldRotationValueGroup
import net.ccbluex.liquidbounce.utils.aiming.RotationManager
import net.ccbluex.liquidbounce.utils.aiming.aim.AimGoal
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.aiming.utils.RotationUtil.angleDifference
import net.ccbluex.liquidbounce.utils.client.chat
import net.ccbluex.liquidbounce.utils.client.warning
import net.ccbluex.liquidbounce.utils.entity.airTicks
import net.ccbluex.liquidbounce.utils.entity.fromClientPlayer
import net.ccbluex.liquidbounce.utils.entity.isCloseToEdge
import net.ccbluex.liquidbounce.utils.entity.moving
import net.ccbluex.liquidbounce.utils.movement.DirectionalInput
import net.minecraft.core.BlockPos
import net.minecraft.world.phys.Vec3
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.sign

object ScaffoldBridgingTelly : ScaffoldBridging("Telly") {

    val isTellying: Boolean
        get() = running && ModuleScaffold.canPlaceInAir

    val isFacingForward: Boolean
        get() = isTellying &&
                (player.airTicks <= straightTicks || isLanding) &&
                ticksUntilJump >= jumpTicks &&
                !(ModuleScaffold.isTowering && aimOnTower)

    val isTellyBridging: Boolean
        get() = ticksUntilJump >= jumpTicks && player.moving && isTellying

    val canTurnAround: Boolean
        get() = ScaffoldRotationValueGroup.calculateTicks(
            Rotation(180f, 70f),
            AimGoal.Kind.FLICK,
            from = Rotation.ZERO,
            size = 40f,
        ) <= 3

    fun waitingLook(): Rotation? = if (isTellying && !player.onGround() && !isFacingForward) {
        Rotation((movement() ?: player.yRot) + 180f, 84f)
    } else {
        null
    }

    val placementPos: Vec3?
        get() = if (isTellying && !player.onGround()) player.position().add(player.deltaMovement) else null

    override val tolerance: Float
        get() = if (isFacingForward) FORWARD_TOLERANCE else 0f

    private var ticksUntilJump = 0

    private var isLanding = false

    private var jumpY = 0.0

    val resetMode by enumChoice("ResetMode", ResetMode.RESET)
    private val straightTicks by int("Straight", 0, 0..5, "ticks")
    private val jumpTicksOpt by intRange("Jump", 0..0, 0..10, "ticks")
    private val aimOnTower by boolean("AimOnTower", true)
    private var jumpTicks = jumpTicksOpt.random()

    override fun enable() {
        if (!canTurnAround) {
            chat(warning(ModuleScaffold.message("telly.slowAim")), ModuleScaffold)
        }
    }

    override fun disable() {
        isLanding = false
        super.disable()
    }

    @Suppress("unused")
    private val gameHandler = handler<GameTickEvent> {
        if (player.onGround()) {
            ticksUntilJump++
        }
    }

    @Suppress("unused")
    private val movementInputHandler = handler<MovementInputEvent> { event ->
        if (!event.directionalInput.isMoving || ModuleScaffold.blockCount <= 0 || !ModuleScaffold.canPlaceInAir) {
            return@handler
        }

        if (!player.onGround()) {
            isLanding = isLanding || !ModuleScaffold.landsOffBridge(event.directionalInput)
            val view = RotationManager.currentRotation
            if (!isLanding && !ModuleScaffold.hasInstantAim && view != null &&
                abs(angleDifference(view.yaw, player.yRot)) > 90f
            ) {
                val back = event.directionalInput.invert()
                val isShort = landsOnBlocks(DirectionalInput.NONE, jump = false) || !landsOnBlocks(back, jump = false)
                event.directionalInput = if (isShort) DirectionalInput.NONE else back
            }
            return@handler
        }
        isLanding = false

        val view = RotationManager.currentRotation
        val isForward = view == null || abs(angleDifference(view.yaw, player.yRot)) <= FORWARD_TOLERANCE

        if (event.jump && !ModuleScaffold.hasInstantAim && !ModuleScaffold.isTowering &&
            !(isForward && landsOnBlocks(event.directionalInput, jump = true))
        ) {
            event.jump = false
        }

        val isStraight = RotationManager.currentRotation == null || straightTicks == 0

        when (resetMode) {
            ResetMode.REVERSE -> event.jump = true
            ResetMode.RESET -> if (isStraight && isForward && ticksUntilJump >= jumpTicks &&
                player.isCloseToEdge(event.directionalInput, 0.5) &&
                landsOnBlocks(event.directionalInput, jump = true)
            ) {
                event.jump = true
            }
        }
    }

    private fun landsOnBlocks(input: DirectionalInput, jump: Boolean): Boolean {
        val simulation = SimulatedPlayer.fromClientPlayer(
            SimulatedInput(input.toInput(jump = jump, sprint = player.isSprinting).toAgent())
        )
        val letGoAt = if (jump && !ModuleScaffold.hasInstantAim) 2 else 0
        return landsOnBlocks(simulation, if (jump) player.y else jumpY, letGoAt)
    }

    private fun landsOnBlocks(simulation: SimulatedPlayer, groundY: Double, letGoAt: Int): Boolean {
        val rowY = floor(groundY) - 1
        val isInstant = ModuleScaffold.hasInstantAim
        val lag = if (isInstant) 0.0 else 0.3
        val reached = ArrayDeque<BlockPos>()
        val placed = ArrayList<BlockPos>()
        var last = BlockPos.containing(simulation.position().x, rowY, simulation.position().z)
        listOf(last).filterTo(reached) { world.getBlockState(it).isAir }
        var due = letGoAt + 1
        for (tick in 1..20) {
            simulation.tick()
            if (tick == letGoAt) {
                simulation.input = SimulatedInput(DirectionalInput.NONE.toInput().toAgent())
            }
            val pos = simulation.position()
            if (pos.y <= groundY) {
                return isStanding(pos, rowY, placed)
            }
            val motion = simulation.deltaMovement
            val cell = BlockPos.containing(pos.x - lag * sideOf(motion.x), rowY, pos.z - lag * sideOf(motion.z))
            steps(last, cell).filterTo(reached) { it !in placed && it !in reached && world.getBlockState(it).isAir }
            last = cell
            if (reached.isNotEmpty() && tick >= due) {
                placed += reached.removeFirst()
                due = tick + if (isInstant) 1 else 2
            }
        }
        return false
    }

    private fun steps(last: BlockPos, cell: BlockPos) = when {
        cell == last -> emptyList()
        cell.x != last.x && cell.z != last.z -> listOf(BlockPos(cell.x, cell.y, last.z), cell)
        else -> listOf(cell)
    }

    private fun sideOf(speed: Double) = if (abs(speed) < 0.05) 0.0 else sign(speed)

    private fun isStanding(pos: Vec3, rowY: Double, placed: List<BlockPos>): Boolean {
        val half = player.bbWidth / 2 - 0.01
        return listOf(-half, half).any { x ->
            listOf(-half, half).any { z ->
                val below = BlockPos.containing(pos.x + x, rowY, pos.z + z)
                below in placed || !world.getBlockState(below).isAir
            }
        }
    }

    @Suppress("unused")
    private val afterJumpHandler = handler<PlayerAfterJumpEvent> {
        ticksUntilJump = 0
        jumpTicks = jumpTicksOpt.random()
        jumpY = player.y
    }

    private const val FORWARD_TOLERANCE = 3f

    enum class ResetMode(override val tag: String) : Tagged {
        REVERSE("Reverse"),
        RESET("Reset")
    }

}
