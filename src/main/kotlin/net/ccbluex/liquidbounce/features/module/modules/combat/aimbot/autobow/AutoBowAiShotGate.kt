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

package net.ccbluex.liquidbounce.features.module.modules.combat.aimbot.autobow

import net.ccbluex.liquidbounce.utils.aiming.RotationManager
import net.ccbluex.liquidbounce.utils.math.toDegrees
import net.ccbluex.liquidbounce.utils.math.toRadians
import net.minecraft.util.Mth
import net.minecraft.world.phys.Vec3
import java.util.UUID
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos

internal class AutoBowAiShotGate {

    private class CachedSolution(
        val target: UUID,
        val tick: Int,
        val solution: AutoBowAiAimSolution,
        val shooter: AutoBowAiShooterState,
    )

    private var lastSolution: CachedSolution? = null
    private var previousAimPoint: Vec3? = null
    private var previousAimTarget: UUID? = null
    private var previousAimTick = -1
    private var holdTicks = 0
    private var holdTarget: UUID? = null

    fun record(target: UUID, tick: Int, solution: AutoBowAiAimSolution, shooter: AutoBowAiShooterState) {
        lastSolution?.takeIf { it.target == target && it.tick < tick }?.let { prev ->
            previousAimPoint = prev.solution.aimPoint
            previousAimTarget = prev.target
            previousAimTick = prev.tick
        }
        lastSolution = CachedSolution(target, tick, solution, shooter)
    }

    fun shouldShoot(target: UUID, tick: Int): Boolean {
        val cached = lastSolution?.takeIf { it.target == target && it.tick == tick } ?: return true
        val solution = cached.solution
        if (solution.clearFactor <= 0.0) {
            holdTicks = 0
            holdTarget = target
            return false
        }
        if (holdTarget != target) {
            holdTarget = target
            holdTicks = 0
        }
        val minClear = if (holdTicks >= 8) 0.52 else 0.72
        val serverRot = RotationManager.serverRotation
        val actualClear = cached.shooter.clearFactor(
            launchDir = serverRot.directionVector.normalize(),
            targetPt = solution.aimPoint,
            flightTicks = solution.flightTicks,
        )
        val clear = minOf(solution.clearFactor, actualClear)
        val effectiveProb = clear * solution.hitProbability
        val minProb = (0.36 - 0.015 * holdTicks).coerceAtLeast(0.18)
        val aimShift = if (previousAimTarget == target && tick - previousAimTick in 1..2) {
            previousAimPoint?.distanceTo(solution.aimPoint) ?: 0.0
        } else {
            0.0
        }
        val maxShift = 0.55 + holdTicks * 0.12
        val dist = solution.distance.coerceAtLeast(3.0)
        val yawErr = abs(Mth.wrapDegrees(serverRot.yaw - solution.rotation.yaw)) *
            cos(solution.rotation.pitch.toDouble().toRadians())
        val pitchErr = abs(serverRot.pitch - solution.rotation.pitch).toDouble()
        val extraHold = (holdTicks - 4).coerceAtLeast(0)
        val maxYaw = minOf(1.5, maxOf(0.38, atan2(0.24, dist).toDegrees()) + extraHold * 0.10)
        val maxPitch = minOf(1.5, maxOf(0.45, atan2(0.36, dist).toDegrees()) + extraHold * 0.10)
        val aligned = yawErr <= maxYaw && pitchErr <= maxPitch
        val ready = clear >= minClear && effectiveProb >= minProb && aimShift <= maxShift && aligned
        holdTicks = if (ready) 0 else holdTicks + 1
        return ready
    }

    fun onShot() {
        holdTicks = 0
    }

    fun reset() {
        lastSolution = null
        previousAimPoint = null
        previousAimTarget = null
        previousAimTick = -1
        holdTicks = 0
        holdTarget = null
    }
}
