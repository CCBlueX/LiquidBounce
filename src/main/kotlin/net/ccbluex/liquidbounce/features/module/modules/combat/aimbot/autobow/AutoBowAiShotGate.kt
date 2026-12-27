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
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.entity.PlayerSimulationCache
import net.ccbluex.liquidbounce.utils.entity.getEyePositionAt
import net.ccbluex.liquidbounce.utils.entity.pingTicks
import net.minecraft.client.player.LocalPlayer
import net.minecraft.world.entity.LivingEntity
import java.util.UUID

internal class AutoBowAiShotGate {

    private class CachedSolution(
        val target: UUID,
        val tick: Int,
        val velocity: Double,
        val solution: AutoBowAiAimSolution,
        val shooter: AutoBowAiShooterState,
    )

    private class AimRecord(
        val target: UUID,
        val targetTick: Int,
        val rotation: Rotation,
    )

    private var lastSolution: CachedSolution? = null
    private val aim1History = ArrayDeque<AimRecord>(8)
    private val aim2History = ArrayDeque<AimRecord>(12)

    fun cachedZero(target: UUID, tick: Int, velocity: Double): AutoBowAiAimSolution? =
        lastSolution?.takeIf { it.target == target && it.tick == tick && it.velocity == velocity }?.solution

    fun recordTracking(
        player: LocalPlayer,
        target: LivingEntity,
        tick: Int,
        delay: Int,
        shooterState: AutoBowAiShooterState,
        solution: AutoBowAiAimSolution,
    ) {
        if (delay == 0) {
            lastSolution = CachedSolution(
                target = target.uuid,
                tick = tick,
                velocity = shooterState.trajectoryInfo.initialVelocity,
                solution = solution,
                shooter = shooterState,
            )
            return
        }
        if (delay != AutoBowAimbotFeature.AIM_DELAY) {
            return
        }
        recordAim(aim1History, target.uuid, tick, tick + 1, solution.rotation)
        val ownPos2 = PlayerSimulationCache.extrapolate(player, 2).getPositionInTicks(0.0)
        val shooter2 = AutoBowAiShooterState.create(
            level = shooterState.level,
            shooter = player,
            trajectoryInfo = shooterState.trajectoryInfo,
            eyePos = player.getEyePositionAt(ownPos2),
        )
        val prevReq = solution.context.req
        val prevTm = prevReq.targetMixture
        val codeSnap = prevReq.codeSnapshot
        val codeLead2 = codeSnap?.let {
            AutoBowMotionPredictor.leadTicks(it.kinematics, 2, player.pingTicks)
        } ?: 0.0
        val req2 = AutoBowAiAimRequest(
            shooterState = shooter2,
            targetMixture = AutoBowAiTargetMixture(
                enemyPos = prevTm.enemyPos,
                originPos = prevTm.originPos,
                targetHeight = prevTm.targetHeight,
                mixture = prevTm.mixture,
                age = prevTm.age,
                totalLead = prevTm.totalLead + (2 - delay),
            ),
            clearMode = AutoBowClearMode.ANY,
            codeSnapshot = codeSnap,
            codeLead = codeLead2,
            codeSkill = prevReq.codeSkill,
        )
        AutoBowAiAimSolver.solve(req2)?.let { sol2 ->
            recordAim(aim2History, target.uuid, tick, tick + 2, sol2.rotation)
        }
    }

    fun shouldShoot(target: UUID, tick: Int, overheld: Int): Boolean {
        val cached = lastSolution?.takeIf { it.target == target && it.tick == tick } ?: return true
        val solution = cached.solution
        val shooter = cached.shooter
        val serverRot = RotationManager.serverRotation
        val actualClear = shooter.spreadClearance(serverRot, solution.flightTicks, AutoBowArrowClearance.SHOOT_SPREAD)
        if (actualClear < CLEAR_FULL) {
            return false
        }
        val dist = shooter.eyePos.distanceTo(solution.context.req.targetMixture.enemyPos).coerceAtLeast(3.0)
        val actualArrival = shooter.arrowPositionAt(serverRot, solution.flightTicks)
        val actualImpact = shooter.impactDirection(serverRot.directionVector.normalize(), solution.flightTicks)
        val actualProb = AutoBowAiMixtureProjection.calibratedGateProbability(
            ctx = solution.context,
            aimPoint = actualArrival,
            impactDir = actualImpact,
            flightTicks = solution.flightTicks,
            dist = dist,
        )
        val isStatic = solution.context.codePath?.isStatic == true
        val coverOk = isStatic || overheld >= 6 || solution.visibleWeight >= 0.35
        if (!coverOk) {
            return false
        }
        val reqProb = AutoBowMotionBayes.requiredHitProbability(dist, overheld)
        if (reqProb > 0.0 && actualProb < reqProb) {
            return false
        }
        return passesAlignmentAndStability(
            targetRotation = solution.rotation,
            prev1 = aim1History.firstOrNull { it.target == target && it.targetTick == tick }?.rotation,
            prev2 = aim2History.firstOrNull { it.target == target && it.targetTick == tick }?.rotation,
            dist = dist,
            overheld = overheld,
            actualProb = actualProb,
        )
    }

    fun onShot() {
        lastSolution = null
    }

    fun reset() {
        lastSolution = null
        aim1History.clear()
        aim2History.clear()
    }

    private fun recordAim(
        deque: ArrayDeque<AimRecord>,
        target: UUID,
        currentTick: Int,
        targetTick: Int,
        rotation: Rotation,
    ) {
        deque.removeAll { it.targetTick < currentTick || (it.target == target && it.targetTick == targetTick) }
        deque.addLast(AimRecord(target, targetTick, rotation))
    }

    private fun passesAlignmentAndStability(
        targetRotation: Rotation,
        prev1: Rotation?,
        prev2: Rotation?,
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
        val needSwitchWait = when {
            dist < 14.0 && actualProb >= 0.72 -> 0
            dist < 14.0 -> 1
            else -> 2
        }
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
}
