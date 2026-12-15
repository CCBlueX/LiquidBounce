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
import net.ccbluex.liquidbounce.event.events.GameTickEvent
import net.ccbluex.liquidbounce.event.events.MovementInputEvent
import net.ccbluex.liquidbounce.event.events.PlayerAfterJumpEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.ModuleScaffold
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.ModuleScaffold.ScaffoldRotationValueGroup
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.ScaffoldEdgeSafety
import net.ccbluex.liquidbounce.utils.aiming.RotationManager
import net.ccbluex.liquidbounce.utils.aiming.aim.AimGoal
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.aiming.utils.RotationUtil.angleDifference
import net.ccbluex.liquidbounce.utils.block.targetfinding.BlockPlacementTarget
import net.ccbluex.liquidbounce.utils.block.targetfinding.BlockPosOffsets
import net.ccbluex.liquidbounce.utils.client.chat
import net.ccbluex.liquidbounce.utils.client.player
import net.ccbluex.liquidbounce.utils.client.warning
import net.ccbluex.liquidbounce.utils.client.world
import net.ccbluex.liquidbounce.utils.entity.airTicks
import net.ccbluex.liquidbounce.utils.entity.fromClientPlayer
import net.ccbluex.liquidbounce.utils.entity.isCloseToEdge
import net.ccbluex.liquidbounce.utils.entity.moving
import net.ccbluex.liquidbounce.utils.math.toRadians
import net.ccbluex.liquidbounce.utils.movement.DirectionalInput
import net.ccbluex.liquidbounce.utils.raytracing.traceFromPoint
import net.minecraft.core.BlockPos
import net.minecraft.core.Vec3i
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.tan

object ScaffoldBridgingTelly : ScaffoldBridging("Telly") {

    private val straightTicks by int("Straight", 0, 0..5, "ticks")
    private val jumpTicksOpt by intRange("Jump", 0..0, 0..10, "ticks")
    private val aimOnTower by boolean("AimOnTower", true)

    private var jumpTicks = jumpTicksOpt.random()
    private var ticksUntilJump = 0
    private var isLanding = false
    private var canLeap = true
    private var input = DirectionalInput.NONE
    private var jumpY = 0.0
    private var held: ScaffoldHeldAim? = null

    val isTellying: Boolean
        get() = running && ModuleScaffold.canPlaceInAir

    override val isFacingForward: Boolean
        get() = isTellying &&
            (player.airTicks <= straightTicks || isLanding) &&
            ticksUntilJump >= jumpTicks &&
            (canLeap || !player.onGround()) &&
            !(ModuleScaffold.isTowering && aimOnTower)

    override val canClickUnseen: Boolean
        get() = !isTellying

    override val tolerance: Float
        get() = if (player.onGround()) 0f else super.tolerance

    override val canPlaceInAir: Boolean
        get() = running && canTurnAround

    override val allowsAfterPlace: Boolean
        get() = !isTellying

    override val isRehearsed: Boolean
        get() = isTellying

    override val usesMidHeightFace: Boolean
        get() = ModuleScaffold.canPlaceInAir

    override val searchedOffsets: List<Vec3i>?
        get() = BlockPosOffsets.DOWN.offsets.takeIf { isPlacingInAir }

    val isTellyBridging: Boolean
        get() = ticksUntilJump >= jumpTicks && player.moving && isTellying

    val isPlacingInAir: Boolean
        get() = isTellying && !player.onGround()

    val canTurnAround: Boolean
        get() = ScaffoldRotationValueGroup.calculateTicks(
            Rotation(180f, 70f),
            AimGoal.Kind.FLICK,
            from = Rotation.ZERO,
            size = 40f,
        ) <= 3

    override val heldYaw: Float?
        get() = if (isPlacingInAir && !ModuleScaffold.hasInstantAim) {
            Rotation.fromRotationVec(-player.deltaMovement.x, 0.0, -player.deltaMovement.z).yaw
        } else {
            null
        }

    override val waitingLook: Rotation?
        get() = if (isTellying && !player.onGround() && !isFacingForward) {
            Rotation((movement() ?: player.yRot) + 180f, 84f)
        } else {
            null
        }

    private val clickDelay: Int
        get() = if (ModuleScaffold.canClickUnseen) 0 else 1

    private val isForward: Boolean
        get() = RotationManager.currentRotation.let { view ->
            view == null || abs(angleDifference(view.yaw, player.yRot)) <= FORWARD_TOLERANCE
        }

    override fun enable() {
        if (!canTurnAround) {
            chat(warning(ModuleScaffold.message("telly.slowAim")), ModuleScaffold)
        }
    }

    override fun disable() {
        onReset()
        super.disable()
    }

    override fun onReset() {
        isLanding = false
        held = null
    }

    @Suppress("unused")
    private val gameHandler = handler<GameTickEvent> {
        if (player.onGround()) {
            ticksUntilJump++
        }
    }

    @Suppress("unused")
    private val movementInputHandler = handler<MovementInputEvent> { event ->
        input = event.directionalInput
        if (!event.directionalInput.isMoving || ModuleScaffold.blockCount <= 0 || !ModuleScaffold.canPlaceInAir) {
            return@handler
        }

        if (!player.onGround()) {
            isLanding = isLanding || !ScaffoldEdgeSafety.landsOffBridge(event.directionalInput, jumpY)
            val view = RotationManager.currentRotation
            if (!isLanding && !ModuleScaffold.hasInstantAim && view != null &&
                abs(angleDifference(view.yaw, player.yRot)) > 90f
            ) {
                val candidates = listOf(DirectionalInput.NONE, event.directionalInput.invert(), event.directionalInput)
                event.directionalInput = candidates.firstOrNull {
                    landsFromAir(it, jumpY, clickDelay, held)
                } ?: DirectionalInput.NONE
                input = event.directionalInput
            }
            return@handler
        }
        handleGroundJump(event)
    }

    @Suppress("unused")
    private val afterJumpHandler = handler<PlayerAfterJumpEvent> {
        ticksUntilJump = 0
        jumpTicks = jumpTicksOpt.random()
        jumpY = player.y
    }

    override fun hold(target: BlockPlacementTarget?, rotation: Rotation?) {
        held = if (isPlacingInAir && target != null && rotation != null) ScaffoldHeldAim(target, rotation) else null
    }

    override fun heldAim(): ScaffoldHeldAim? {
        if (!isPlacingInAir || held?.clickTicks(input)?.none() != false) {
            held = null
        }
        return held
    }

    override fun placementPos(aimAt: (pos: Vec3, margin: Float) -> Rotation?): Vec3? {
        if (!isPlacingInAir || held != null) {
            return null
        }
        if (ModuleScaffold.hasInstantAim) {
            return player.position().add(player.deltaMovement)
        }

        val simulation = SimulatedPlayer.fromClientPlayer(input, jump = false)
        val ahead = List(6) {
            simulation.tick()
            simulation.position()
        }
        val steady = ModuleScaffold.HELD_LOOK_TOLERANCE
        val arrival = listOf(steady, steady / 2, 0f).firstNotNullOfOrNull { margin ->
            ahead.withIndex().firstOrNull { (index, pos) ->
                val ticks = index + 1
                pos.y > jumpY && ModuleScaffold.clicker.willClickAt(ticks) && aimAt(pos, margin)?.let { rotation ->
                    val turn = ScaffoldRotationValueGroup.calculateTicks(rotation, AimGoal.Kind.FLICK, size = 3f)
                    turn + clickDelay <= ticks
                } == true
            }
        }
        return arrival?.value ?: ahead.first()
    }

    override fun canJumpAtEdge(input: DirectionalInput): Boolean? =
        if (isTellying) {
            (ModuleScaffold.hasInstantAim || isForward) && landsAfterJump(input, straightTicks, clickDelay)
        } else {
            null
        }

    override fun targetedPosition(blockPos: BlockPos, defaultTarget: BlockPos, isJumpingInPlace: Boolean): BlockPos =
        if (!isJumpingInPlace && isPlacingInAir && defaultTarget.y >= floor(jumpY) &&
            world.getBlockState(defaultTarget.below()).isAir
        ) {
            defaultTarget.below()
        } else {
            defaultTarget
        }

    private fun handleGroundJump(event: MovementInputEvent) {
        isLanding = false
        canLeap = landsAfterJump(event.directionalInput, straightTicks, clickDelay)

        if (event.jump && !ModuleScaffold.hasInstantAim && !ModuleScaffold.isTowering && !(isForward && canLeap)) {
            event.jump = false
        }

        val view = RotationManager.currentRotation
        val isStraight = straightTicks == 0 || view == null || abs(view.pitch - player.xRot) <= FORWARD_TOLERANCE

        if (isStraight && isForward && canLeap && ticksUntilJump >= jumpTicks &&
            player.isCloseToEdge(event.directionalInput, 0.5)
        ) {
            event.jump = true
        }
    }

}

private fun ScaffoldHeldAim.clickTicks(input: DirectionalInput, view: Rotation? = null): Sequence<Int> {
    if (!world.getBlockState(target.placedBlock).canBeReplaced()) {
        return emptySequence()
    }
    val simulation = SimulatedPlayer.fromClientPlayer(input, jump = false)
    return generateSequence { simulation.tick() }.take(20).takeWhile { !simulation.onGround() }
        .mapIndexedNotNull { index, _ ->
            val aim = view?.takeIf { index == 0 } ?: rotation
            val hit = traceFromPoint(start = simulation.eyePosition, direction = aim.viewVector)
            (index + 1).takeIf { target.doesCrosshairTargetMatchRequirements(hit) }
        }
}

private fun landsFromAir(
    input: DirectionalInput,
    jumpY: Double,
    clickDelay: Int,
    held: ScaffoldHeldAim?,
): Boolean {
    val simulation = SimulatedPlayer.fromClientPlayer(
        SimulatedInput(input.toInput(jump = false, sprint = player.isSprinting).toAgent())
    )
    val late = if (ModuleScaffold.hasInstantAim) 0 else clickDelay
    val ticks = held?.clickTicks(input, RotationManager.currentRotation)
        ?.filter(ModuleScaffold.clicker::willClickAt)
        ?.toList()
        .orEmpty()
    val heldTick = ticks.firstOrNull { it == 1 } ?: ticks.firstOrNull { it + late in ticks }?.plus(late)
    val first = heldTick?.let { held?.target?.placedBlock }
    return simulatesSafeLanding(
        simulation,
        jumpY,
        letGoAt = 0,
        firstClick = heldTick ?: (1 + late),
        clickDelay = clickDelay,
        first = first,
    )
}

private fun landsAfterJump(input: DirectionalInput, straightTicks: Int, clickDelay: Int): Boolean {
    val simulation = SimulatedPlayer.fromClientPlayer(
        SimulatedInput(input.toInput(jump = true, sprint = player.isSprinting).toAgent())
    )
    val isInstant = ModuleScaffold.hasInstantAim
    val late = if (isInstant) 0 else clickDelay
    val letGoAt = if (isInstant) 0 else 2
    val turn = ScaffoldRotationValueGroup.calculateTicks(
        Rotation(180f, 80f),
        AimGoal.Kind.FLICK,
        from = Rotation.ZERO,
        size = 3f,
    )
    val firstClick = maxOf(letGoAt, straightTicks + maxOf(turn, clickDelay)) + 1 + late
    return simulatesSafeLanding(simulation, player.y, letGoAt, firstClick, clickDelay)
}

private fun simulatesSafeLanding(
    simulation: SimulatedPlayer,
    groundY: Double,
    letGoAt: Int,
    firstClick: Int,
    clickDelay: Int,
    first: BlockPos? = null,
): Boolean {
    val rowY = floor(groundY) - 1
    val gap = (if (ModuleScaffold.hasInstantAim) 1 else 2) + clickDelay
    val slack = if (letGoAt == 0) 1 else 0
    val reached = ArrayDeque<BlockPos>()
    val placed = ArrayList<BlockPos>()
    var last = BlockPos.containing(simulation.position().x, rowY, simulation.position().z)
    if (world.getBlockState(last).isAir) {
        reached.add(last)
    }
    var due = firstClick
    val reach = player.blockInteractionRange()
    val reachSqr = reach * reach
    for (tick in 1..100) {
        simulation.tick()
        if (tick == letGoAt) {
            simulation.input = SimulatedInput(DirectionalInput.NONE.toInput().toAgent())
        }
        val pos = simulation.position()
        if (pos.y <= groundY) {
            val late = (due - tick).coerceIn(0, slack)
            return isStanding(pos, rowY, placed.dropLast(late))
        }
        val cell = placeableCell(simulation, rowY)
        if (!isWithinReach(cell, simulation.eyePosition, reachSqr)) {
            return false
        }
        steps(last, cell).filterTo(reached) { it !in placed && it !in reached && world.getBlockState(it).isAir }
        last = cell
        if (tick >= due && ModuleScaffold.clicker.willClickAt(tick) &&
            placeNextSimulated(simulation, rowY, reached, placed, first)
        ) {
            due = tick + gap
        }
    }
    return false
}

private fun placeNextSimulated(
    simulation: SimulatedPlayer,
    rowY: Double,
    reached: ArrayDeque<BlockPos>,
    placed: MutableList<BlockPos>,
    first: BlockPos?,
): Boolean {
    val next = first?.takeIf { placed.isEmpty() } ?: nextPlacement(simulation, rowY, reached, placed) ?: return false
    reached.remove(next)
    placed += next
    return true
}

private fun nextPlacement(
    simulation: SimulatedPlayer,
    rowY: Double,
    reached: Collection<BlockPos>,
    placed: List<BlockPos>,
): BlockPos? {
    val step = placeableCell(simulation, rowY + 1)
    val isClimbing = ModuleScaffold.sameYPosition(simulation.blockPosition()).y == step.y
    val isSupported = step.below() in placed || !world.getBlockState(step.below()).isAir
    val next = reached.firstOrNull()
        ?: step.takeIf { isClimbing && isSupported && it !in placed && world.getBlockState(it).isAir }
    val reach = player.blockInteractionRange()
    return next?.takeIf { isWithinReach(it, simulation.eyePosition, reach * reach) }
}

private fun isWithinReach(pos: BlockPos, eyes: Vec3, reachSqr: Double) =
    AABB(pos).distanceToSqr(eyes) <= reachSqr

private fun steps(last: BlockPos, cell: BlockPos) = when {
    cell == last -> emptyList()
    cell.x != last.x && cell.z != last.z -> listOf(BlockPos(cell.x, cell.y, last.z), cell)
    else -> listOf(cell)
}

private fun isStanding(pos: Vec3, rowY: Double, placed: List<BlockPos>): Boolean {
    val half = player.bbWidth / 2 - 0.01
    val offsets = doubleArrayOf(-half, half)
    return offsets.any { x ->
        offsets.any { z ->
            val below = BlockPos.containing(pos.x + x, rowY, pos.z + z)
            below in placed || !world.getBlockState(below).getCollisionShape(world, below).isEmpty
        }
    }
}

private fun placeableCell(simulation: SimulatedPlayer, rowY: Double): BlockPos {
    val pos = simulation.position()
    if (ModuleScaffold.hasInstantAim) {
        return BlockPos.containing(pos.x, rowY, pos.z)
    }

    val steadyAim = 2 * tan(ModuleScaffold.HELD_LOOK_TOLERANCE.toDouble().toRadians())
    val height = simulation.eyePosition.y - rowY - 1
    val motion = simulation.deltaMovement
    val lag = steadyAim * (height + 0.5) * (height + 1)
    val behind = pos.subtract(Vec3(motion.x, 0.0, motion.z).normalize().scale(lag))
    return BlockPos.containing(behind.x, rowY, behind.z)
}
