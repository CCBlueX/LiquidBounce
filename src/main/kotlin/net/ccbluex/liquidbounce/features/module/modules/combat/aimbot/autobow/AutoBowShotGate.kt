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

import net.ccbluex.liquidbounce.features.module.MinecraftShortcuts
import net.ccbluex.liquidbounce.features.module.modules.movement.ModuleFreeze
import net.ccbluex.liquidbounce.utils.aiming.RotationManager
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.render.trajectory.TrajectoryInfo
import net.minecraft.world.entity.Entity
import net.minecraft.world.phys.Vec3
import java.util.UUID

internal class AutoBowShotGate : MinecraftShortcuts {

    private class AimRecord(
        val target: UUID,
        val targetTick: Int,
        val rotation: Rotation,
    )

    private class CachedZeroAim(
        val target: UUID,
        val tick: Int,
        val velocity: Double,
        val solution: AutoBowArrowSolution,
    )

    private val aim1History = ArrayDeque<AimRecord>(8)
    private val aim2History = ArrayDeque<AimRecord>(12)
    private var cachedZeroAim: CachedZeroAim? = null

    fun shooterInheritedVelocity(trajectoryInfo: TrajectoryInfo): Vec3 {
        if (!trajectoryInfo.copiesPlayerVelocity || ModuleFreeze.running) {
            return Vec3.ZERO
        }
        val delta = player.deltaMovement
        return Vec3(delta.x, if (player.onGround()) 0.0 else delta.y, delta.z)
    }

    fun recordAim1(targetId: UUID, currentTick: Int, targetTick: Int, rotation: Rotation) {
        aim1History.removeAll { it.targetTick < currentTick || (it.target == targetId && it.targetTick == targetTick) }
        aim1History.addLast(AimRecord(targetId, targetTick, rotation))
    }

    fun recordAim2(targetId: UUID, currentTick: Int, targetTick: Int, rotation: Rotation) {
        aim2History.removeAll { it.targetTick < currentTick || (it.target == targetId && it.targetTick == targetTick) }
        aim2History.addLast(AimRecord(targetId, targetTick, rotation))
    }

    fun recordZeroAim(targetId: UUID, tick: Int, velocity: Double, solution: AutoBowArrowSolution) {
        cachedZeroAim = CachedZeroAim(targetId, tick, velocity, solution)
    }

    fun shouldShoot(
        target: Entity,
        tick: Int,
        path: AutoBowPredictedPath,
        kinematics: AutoBowMotionKinematics,
        lead0: Double,
        trajectoryInfo: TrajectoryInfo,
    ): Boolean {
        val source = player.eyePosition.subtract(0.0, 0.1, 0.0)
        val shooterVel = shooterInheritedVelocity(trajectoryInfo)
        val sol0 = zeroDelaySolution(
            target = target,
            tick = tick,
            path = path,
            lead0 = lead0,
            source = source,
            shooterVel = shooterVel,
            trajectoryInfo = trajectoryInfo,
        ) ?: return false
        val overheld = (player.ticksUsingItem - AutoBowAutoShootFeature.chargedTicks).coerceAtLeast(0)
        val dist = player.eyePosition.distanceTo(kinematics.pos)
        val bodyHalfHeight = if (path.isSneaking) 0.75 else 0.90
        val arrival = AutoBowArrowSolver.arrowPositionAt(
            source = source,
            shooterVelocity = shooterVel,
            rotation = RotationManager.serverRotation,
            trajectoryInfo = trajectoryInfo,
            flightTicks = sol0.flightTicks,
        )
        val actualProb = path.hitProbabilityAtPoint(
            arrival.subtract(0.0, bodyHalfHeight, 0.0),
            lead0 + sol0.flightTicks,
        )
        val reqProb = AutoBowMotionBayes.requiredHitProbability(dist, overheld)
        return passesAlignmentAndStability(
            targetId = target.uuid,
            currentTick = tick,
            targetRotation = sol0.rotation,
            dist = dist,
            overheld = overheld,
            actualProb = actualProb,
        ) && passesClearance(source, shooterVel, trajectoryInfo, sol0.flightTicks) &&
            passesCoverCheck(path, lead0 + sol0.flightTicks, overheld) &&
            (reqProb <= 0.0 || actualProb >= reqProb)
    }

    fun clear() {
        aim1History.clear()
        aim2History.clear()
        cachedZeroAim = null
    }

    private fun zeroDelaySolution(
        target: Entity,
        tick: Int,
        path: AutoBowPredictedPath,
        lead0: Double,
        source: Vec3,
        shooterVel: Vec3,
        trajectoryInfo: TrajectoryInfo,
    ): AutoBowArrowSolution? {
        cachedZeroAim?.takeIf {
            it.target == target.uuid && it.tick == tick && it.velocity == trajectoryInfo.initialVelocity
        }?.let { return it.solution }
        val request = AutoBowArrowRequest(
            source = source,
            shooterVelocity = shooterVel,
            path = path,
            lead = lead0,
            trajectoryInfo = trajectoryInfo,
            clearMode = AutoBowClearMode.ANY,
        )
        return AutoBowArrowSolver.solveBestAim(world, player, request)
    }

    private fun passesAlignmentAndStability(
        targetId: UUID,
        currentTick: Int,
        targetRotation: Rotation,
        dist: Double,
        overheld: Int,
        actualProb: Double,
    ): Boolean {
        val highConfBoost = if (actualProb >= 0.74) 1.30 else 1.0
        val baseLim = maxOf(0.26, Math.toDegrees(0.21 / maxOf(dist, 5.0))) * highConfBoost
        val permCap = minOf(
            if (dist < 15.0) 0.88 else 0.92,
            maxOf(0.40, Math.toDegrees(0.42 / maxOf(dist, 5.0))),
        )
        val maxAng = minOf(permCap, baseLim + 0.095 * minOf(overheld, 12))
        if (RotationManager.serverRotation.directionAngleTo(targetRotation) > maxAng) {
            return false
        }
        val prev1 = aim1History.firstOrNull { it.target == targetId && it.targetTick == currentTick }?.rotation
        val prev2 = aim2History.firstOrNull { it.target == targetId && it.targetTick == currentTick }?.rotation
        val needSwitchWait = if (dist < 14.0) 1 else 2
        val prev2Ok = if (prev2 == null) {
            overheld >= needSwitchWait
        } else {
            prev2.directionAngleTo(targetRotation) <= maxAng
        }
        val prev1Ok = overheld >= 3 || dist < 12.0 || prev1 == null ||
            prev1.directionAngleTo(targetRotation) <= maxOf(
                0.42,
                Math.toDegrees(0.36 / maxOf(dist, 6.0)) + 0.20 * overheld,
            )
        return prev2Ok && prev1Ok
    }

    private fun passesClearance(
        source: Vec3,
        shooterVel: Vec3,
        trajectoryInfo: TrajectoryInfo,
        flightTicks: Double,
    ): Boolean {
        val curQuery = AutoBowSpreadQuery(
            source = source,
            shooterVelocity = shooterVel,
            rotation = RotationManager.serverRotation,
            trajectoryInfo = trajectoryInfo,
            flightTicks = flightTicks,
            spread = AutoBowArrowClearance.SHOOT_SPREAD,
        )
        return AutoBowArrowClearance.spreadClearance(world, player, curQuery) >= CLEAR_FULL
    }

    private fun passesCoverCheck(path: AutoBowPredictedPath, arrivalTick: Double, overheld: Int): Boolean {
        if (path.isStatic || overheld >= 6) {
            return true
        }
        val eye = player.eyePosition
        val visWeight = path.visibleModeWeight(arrivalTick) { point ->
            AutoBowArrowClearance.isSightClear(world, player, eye, point)
        }
        return visWeight >= 0.35
    }
}
