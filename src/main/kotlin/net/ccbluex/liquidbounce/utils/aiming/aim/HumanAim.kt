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
package net.ccbluex.liquidbounce.utils.aiming.aim

import net.ccbluex.agent.simulation.Forecast
import net.ccbluex.agent.simulation.SimulatedInput
import net.ccbluex.agent.simulation.SimulatedPlayer
import net.ccbluex.agent.v26_3.toAgent
import net.ccbluex.liquidbounce.config.types.group.ModeValueGroup
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.aiming.data.RotationDelta
import net.ccbluex.liquidbounce.utils.aiming.point.PointInsideBox
import net.ccbluex.liquidbounce.utils.aiming.utils.RotationUtil
import net.ccbluex.liquidbounce.utils.client.mc
import net.ccbluex.liquidbounce.utils.client.player
import net.ccbluex.liquidbounce.utils.entity.interpolationTarget
import net.ccbluex.liquidbounce.utils.entity.lastPos
import net.ccbluex.liquidbounce.utils.math.fma
import net.ccbluex.liquidbounce.utils.math.minus
import net.ccbluex.liquidbounce.utils.math.plus
import net.ccbluex.liquidbounce.utils.movement.DirectionalInput
import net.ccbluex.liquidbounce.utils.movement.inputFrameYaw
import net.minecraft.util.Mth
import net.minecraft.world.phys.Vec3
import java.util.Random
import kotlin.math.abs
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private const val SPOT_SIZE = 3f

class HumanAim(parent: ModeValueGroup<*>) : Aim("Human", parent) {

    private val precision by float("Precision", 0.5f, 0f..1f)

    private var hand: Hand? = null
    private var trail = Trail()
    private var opponentId: Int? = null

    override fun turn(view: Rotation, goal: AimGoal, isFresh: Boolean): RotationDelta {
        val hand = hand?.takeUnless { isFresh } ?: Hand(Random()).also { hand = it }
        hand.precision = precision
        val opponent = goal.entity
        if (isFresh || opponent?.id != opponentId) {
            opponentId = opponent?.id
            trail = Trail()
        }

        if (opponent != null) {
            val eyes = player.eyePosition
            hand.mouseStep = RotationUtil.gcd.toFloat()
            val shown = eyes.fma(eyes.distanceTo(opponent.boundingBox.center), goal.rotation.directionVector)
            val point = shown + (opponent.interpolationTarget - opponent.position())
            return hand.follow(view, trail.sight(goal, point, eyes, nextEyes(eyes)))
        }

        val turn = hand.turn(view, AimGoal(goal.rotation, SPOT_SIZE, SPOT_SIZE), isPlace = goal.width > 0f)
        val left = view.rotationDeltaTo(goal.rotation)
        val isNear = max(abs(left.deltaYaw), abs(left.deltaPitch)) <= SPOT_SIZE / 2
        return if (isNear && min(goal.width, goal.height) < SPOT_SIZE) left else turn
    }

    private fun nextEyes(eyes: Vec3): List<Vec3> {
        if (player.isPassenger) {
            val step = player.position() - player.lastPos
            return List(2) { tick -> eyes + step.scale(tick + 1.0) }
        }

        val keys = DirectionalInput(mc.options).toInput(
            jump = mc.options.keyJump.isDown,
            sneak = player.isShiftKeyDown,
            sprint = player.isSprinting,
        )
        val simulated = SimulatedPlayer.fromPlayer(player, SimulatedInput(keys.toAgent()), false)
        simulated.yRot = inputFrameYaw()
        val forecast = Forecast(simulated)
        return List(2) { tick -> eyes + (forecast.getSnapshotAt(tick + 1).pos - player.position()) }
    }

    override fun ticksToReach(from: Rotation, goal: AimGoal): Int {
        val distance = from.rotationDeltaTo(goal.rotation).length()
        val halfWidth = if (goal.entity == null) SPOT_SIZE / 2 else goal.halfWidth
        if (distance <= halfWidth) {
            return 0
        }

        return (12f - 6f * precision + 1.8f * log2(distance / halfWidth + 1f)).roundToInt()
    }

    override fun adjust(point: PointInsideBox, eyes: Vec3, isExempt: (Vec3) -> Boolean): PointInsideBox {
        val box = point.box
        val center = Vec3(box.center.x, Mth.lerp(0.7, box.minY, box.maxY), box.center.z)
        return if (isExempt(center)) point else PointInsideBox(center, box)
    }

}
