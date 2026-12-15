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
package net.ccbluex.liquidbounce.utils.aiming

import net.ccbluex.liquidbounce.utils.aiming.aim.Aim
import net.ccbluex.liquidbounce.utils.aiming.aim.AimGoal
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.aiming.features.MovementCorrection
import net.ccbluex.liquidbounce.utils.aiming.features.SilentMovementKeys
import net.ccbluex.liquidbounce.utils.aiming.utils.RotationUtil
import net.ccbluex.liquidbounce.utils.aiming.utils.RotationUtil.angleDifference
import net.ccbluex.liquidbounce.utils.aiming.utils.withFixedYaw
import net.ccbluex.liquidbounce.utils.client.player
import net.ccbluex.liquidbounce.utils.entity.rotation
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

internal class RotationStepper {

    private var lastAim: Aim? = null
    private var yawFollowsPlayer = false
    private var pitchFollowsPlayer = false
    private var lastCamera = Rotation.ZERO

    fun reset() {
        lastAim = null
        yawFollowsPlayer = false
        pitchFollowsPlayer = false
    }

    fun clearAim() {
        lastAim = null
    }

    fun recordCamera(camera: Rotation) {
        lastCamera = camera
    }

    fun isTurning(view: Rotation, target: RotationTarget): Boolean {
        val aim = target.aim ?: return true
        val isDue = target.isDue ?: return true
        return aim.shouldTurn(isDue, aim.ticksToReach(view, aimGoalFor(view, target)))
    }

    fun step(
        current: Rotation?,
        target: RotationTarget,
        lead: RotationTarget?,
        requests: List<RotationTarget>,
    ): Rotation? {
        val camera = player.rotation
        val yawTarget = requests.firstOrNull { it.yaw != null }
        val pitchTarget = requests.firstOrNull { it.pitch != null }
        val returns = target.movementCorrection != MovementCorrection.CHANGE_LOOK
        val yawReturns = returns && yawTarget == null
        val pitchReturns = returns && pitchTarget == null
        yawFollowsPlayer = yawFollowsPlayer && yawReturns
        pitchFollowsPlayer = pitchFollowsPlayer && pitchReturns
        val view = followed(current ?: camera, camera)
        val own = if (returns) camera else view
        val goal = Rotation(yawTarget?.yaw ?: own.yaw, pitchTarget?.pitch ?: own.pitch)
        val step = RotationUtil.gcd.toFloat()
        val aim = target.aim
        val delta = aim?.turn(view, aimGoalFor(view, goal, yawTarget, pitchTarget, step), aim !== lastAim)
            ?: view.rotationDeltaTo(goal)
        lastAim = aim

        val turned = RotationUtil.turnByCounts(
            view,
            counts(delta.deltaYaw, yawTarget == null && !yawReturns || yawFollowsPlayer, step),
            counts(delta.deltaPitch, pitchTarget == null && !pitchReturns || pitchFollowsPlayer, step),
        )
        val next = arrived(view, turned, camera, yawReturns, pitchReturns, step)
        return if (lead == null && yawFollowsPlayer && pitchFollowsPlayer) {
            release(next)
            null
        } else {
            next
        }
    }

    private fun counts(delta: Float, stays: Boolean, step: Float) =
        if (stays) 0 else (delta / step).roundToInt()

    fun release(current: Rotation?) {
        current?.let { rotation ->
            player.yRot = player.withFixedYaw(rotation)
            player.yBob = player.yRot
            player.yBobO = player.yRot
        }
        reset()
        SilentMovementKeys.reset()
    }

    private fun followed(last: Rotation, camera: Rotation) = Rotation(
        if (yawFollowsPlayer) last.yaw + angleDifference(camera.yaw, last.yaw) else last.yaw,
        if (pitchFollowsPlayer) camera.pitch else last.pitch,
    )

    private fun arrived(
        view: Rotation,
        turned: Rotation,
        camera: Rotation,
        yawReturns: Boolean,
        pitchReturns: Boolean,
        step: Float,
    ): Rotation {
        val yawLeft = angleDifference(camera.yaw, turned.yaw)
        val yawMoves = abs(angleDifference(camera.yaw, lastCamera.yaw)) >= step / 2
        val pitchMoves = abs(camera.pitch - lastCamera.pitch) >= step / 2
        yawFollowsPlayer = yawReturns && arrives(angleDifference(camera.yaw, view.yaw), yawLeft, step, yawMoves)
        pitchFollowsPlayer = pitchReturns &&
            arrives(camera.pitch - view.pitch, camera.pitch - turned.pitch, step, pitchMoves)
        return Rotation(
            if (yawFollowsPlayer) turned.yaw + yawLeft else turned.yaw,
            if (pitchFollowsPlayer) camera.pitch else turned.pitch,
        )
    }

    private fun arrives(before: Float, after: Float, step: Float, moves: Boolean) =
        abs(after) < step / 2 || before * after < 0f && (moves || abs(after) <= step)

}

internal fun aimGoalFor(view: Rotation, target: RotationTarget) = aimGoalFor(
    view,
    target.rotation(view),
    target.takeIf { it.yaw != null },
    target.takeIf { it.pitch != null },
    RotationUtil.gcd.toFloat(),
)

internal fun aimGoalFor(
    view: Rotation,
    goal: Rotation,
    yawTarget: RotationTarget?,
    pitchTarget: RotationTarget?,
    step: Float,
): AimGoal {
    val owner = yawTarget.takeIf { it === pitchTarget }
    val surface = owner?.hitSurface
    val entity = (yawTarget ?: pitchTarget)?.entity
    val kind = when {
        yawTarget == null && pitchTarget == null -> AimGoal.Kind.CAMERA
        entity != null -> AimGoal.Kind.ENTITY
        (yawTarget ?: pitchTarget)?.isRehearsed == true -> AimGoal.Kind.FLICK
        else -> AimGoal.Kind.BLOCK
    }
    if (surface != null) {
        val eyes = owner.eyePosition
        return surface.aimGoal(goal, eyes, surface.isHitBy(eyes, view), kind, entity)
    }

    val yawTolerance = yawTarget?.tolerance ?: 0f
    val pitchTolerance = pitchTarget?.tolerance ?: 0f
    val delta = view.rotationDeltaTo(goal)
    val reached = abs(delta.deltaYaw) < max(yawTolerance, step / 2) &&
        abs(delta.deltaPitch) < max(pitchTolerance, step / 2)
    return AimGoal(goal, yawTolerance * 2, pitchTolerance * 2, reached, kind, entity = entity)
}
