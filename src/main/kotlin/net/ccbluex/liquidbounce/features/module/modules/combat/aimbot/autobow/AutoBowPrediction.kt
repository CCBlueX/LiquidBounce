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

import net.ccbluex.agent.simulation.PositionExtrapolation
import net.ccbluex.liquidbounce.config.types.group.ToggleableValueGroup
import net.ccbluex.liquidbounce.event.events.RotationUpdateEvent
import net.ccbluex.liquidbounce.event.events.WorldChangeEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.modules.movement.ModuleFreeze
import net.ccbluex.liquidbounce.features.module.modules.render.debug.DebugCollection
import net.ccbluex.liquidbounce.features.module.modules.render.debug.DebuggedPoint
import net.ccbluex.liquidbounce.features.module.modules.render.debug.debugGeometry
import net.ccbluex.liquidbounce.render.engine.type.Color4b
import net.ccbluex.liquidbounce.utils.aiming.RotationManager
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.entity.PlayerSimulationCache
import net.ccbluex.liquidbounce.utils.entity.getEyePositionAt
import net.ccbluex.liquidbounce.utils.entity.pingTicks
import net.ccbluex.liquidbounce.utils.entity.serverPosition
import net.ccbluex.liquidbounce.utils.kotlin.EventPriorityConvention
import net.ccbluex.liquidbounce.utils.render.trajectory.TrajectoryInfo
import net.minecraft.core.BlockPos
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.BowItem
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.Vec3
import java.util.UUID
import kotlin.math.exp

internal class AutoBowAimCandidate(
    val rotation: Rotation,
    val hitProbability: Double,
)

internal object AutoBowPrediction : ToggleableValueGroup(
    AutoBowAimbotFeature,
    "MotionPrediction",
    true,
) {

    private class CachedPrediction(
        val target: UUID,
        val tick: Int,
        val path: AutoBowPredictedPath,
        val kinematics: AutoBowMotionKinematics,
    )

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

    private class ShotEvaluation(
        val path: AutoBowPredictedPath,
        val source: Vec3,
        val shooterVel: Vec3,
        val trajectoryInfo: TrajectoryInfo,
        val lead0: Double,
        val flightTicks: Double,
    )

    private class ImmSnapshot(
        val tick: Int,
        val pred4: Array<Vec3>,
        val pred8: Array<Vec3>,
    )

    private val history = AutoBowMotionHistory()
    private val cachedPredictions = hashMapOf<UUID, CachedPrediction>()
    private val immPosteriors = hashMapOf<UUID, DoubleArray>()
    private val immHistory = hashMapOf<UUID, ArrayDeque<ImmSnapshot>>()
    private val aim1History = ArrayDeque<AimRecord>(8)
    private val aim2History = ArrayDeque<AimRecord>(12)
    private var cachedZeroAim: CachedZeroAim? = null

    var tick = 0
        private set

    @Suppress("unused")
    private val historyHandler = handler<RotationUpdateEvent>(priority = EventPriorityConvention.FIRST_PRIORITY) {
        tick++
        cachedPredictions.clear()
        cachedZeroAim = null
        history.record(world, tick)
        updateImmPosteriors()
    }

    @Suppress("unused")
    private val worldChangeHandler = handler<WorldChangeEvent> {
        clearState()
    }

    fun canPredict(target: Entity): Boolean = target is Player &&
        !target.isPassenger &&
        !target.isFallFlying &&
        !history.isHovering(target.uuid)

    fun motion(target: Entity, delay: Int): PositionExtrapolation {
        if (!running || !canPredict(target)) {
            return PlayerSimulationCache.extrapolate(target, delay)
        }
        val prediction = predictionFor(target) ?: return PlayerSimulationCache.extrapolate(target, delay)
        val lead = AutoBowMotionPredictor.leadTicks(prediction.kinematics, delay, player.pingTicks)

        debugGeometry("Path") {
            DebugCollection((0..40).map { DebuggedPoint(prediction.path.positionAt(lead + it), Color4b.GREEN, 0.05) })
        }

        return prediction.path.toExtrapolation(lead)
    }

    fun aimRotation(
        target: LivingEntity,
        delay: Int,
        trajectoryInfo: TrajectoryInfo,
        sourcePos: Vec3,
        clearMode: AutoBowClearMode,
    ): Rotation? = aimCandidate(
        target = target,
        delay = delay,
        trajectoryInfo = trajectoryInfo,
        sourcePos = sourcePos,
        clearMode = clearMode,
    )?.rotation

    fun aimCandidate(
        target: LivingEntity,
        delay: Int,
        trajectoryInfo: TrajectoryInfo,
        sourcePos: Vec3,
        clearMode: AutoBowClearMode,
    ): AutoBowAimCandidate? {
        val prediction = predictionFor(target) ?: return null
        val lead = AutoBowMotionPredictor.leadTicks(prediction.kinematics, delay, player.pingTicks)
        val request = AutoBowArrowRequest(
            source = sourcePos,
            shooterVelocity = shooterInheritedVelocity(trajectoryInfo),
            path = prediction.path,
            lead = lead,
            trajectoryInfo = trajectoryInfo,
            clearMode = clearMode,
        )
        val sol = AutoBowArrowSolver.solveBestAim(world, player, request) ?: return null
        if (delay == AutoBowAimbotFeature.AIM_DELAY) {
            recordImmSnapshot(target.uuid, prediction.path)
            recordAim1(target.uuid, tick + 1, sol.rotation)
            val lead2 = AutoBowMotionPredictor.leadTicks(prediction.kinematics, 2, player.pingTicks)
            val ownPos2 = PlayerSimulationCache.extrapolate(player, 2).getPositionInTicks(0.0)
            val req2 = AutoBowArrowRequest(
                source = player.getEyePositionAt(ownPos2).subtract(0.0, 0.1, 0.0),
                shooterVelocity = request.shooterVelocity,
                path = prediction.path,
                lead = lead2,
                trajectoryInfo = trajectoryInfo,
                clearMode = AutoBowClearMode.ANY,
            )
            AutoBowArrowSolver.solveBestAim(world, player, req2)?.let { sol2 ->
                recordAim2(target.uuid, tick + 2, sol2.rotation)
            }
        } else if (delay == 0) {
            cachedZeroAim = CachedZeroAim(target.uuid, tick, trajectoryInfo.initialVelocity, sol)
        }
        val prob = prediction.path.hitProbabilityAt(lead + sol.flightTicks)
        return AutoBowAimCandidate(sol.rotation, prob)
    }

    fun shouldShoot(target: Entity): Boolean {
        if (!running || player.useItem.item !is BowItem || !canPredict(target)) {
            return true
        }
        val prediction = predictionFor(target) ?: return true
        val trajectoryInfo = AutoBowAimbotFeature.bowTrajectoryInfo(player.useItem, 0) ?: return true
        val lead0 = AutoBowMotionPredictor.leadTicks(prediction.kinematics, 0, player.pingTicks)
        val source = player.eyePosition.subtract(0.0, 0.1, 0.0)
        val shooterVel = shooterInheritedVelocity(trajectoryInfo)
        val sol0 = zeroDelaySolution(
            target = target,
            prediction = prediction,
            lead0 = lead0,
            source = source,
            shooterVel = shooterVel,
            trajectoryInfo = trajectoryInfo,
        ) ?: return false
        val overheld = (player.ticksUsingItem - AutoBowAutoShootFeature.chargedTicks).coerceAtLeast(0)
        val dist = player.eyePosition.distanceTo(prediction.kinematics.pos)
        val prev1 = aim1ForCurrentTick(target.uuid)
        val prev2 = aim2ForCurrentTick(target.uuid)

        val eval = ShotEvaluation(
            path = prediction.path,
            source = source,
            shooterVel = shooterVel,
            trajectoryInfo = trajectoryInfo,
            lead0 = lead0,
            flightTicks = sol0.flightTicks,
        )
        val bodyHalfHeight = if (eval.path.isSneaking) 0.75 else 0.90
        val arrival = AutoBowArrowSolver.arrowPositionAt(
            source = eval.source,
            shooterVelocity = eval.shooterVel,
            rotation = RotationManager.serverRotation,
            trajectoryInfo = eval.trajectoryInfo,
            flightTicks = eval.flightTicks,
        )
        val actualProb = eval.path.hitProbabilityAtPoint(
            arrival.subtract(0.0, bodyHalfHeight, 0.0),
            eval.lead0 + eval.flightTicks,
        )
        val reqProb = AutoBowMotionPredictor.requiredHitProbability(dist, overheld)
        return passesAlignmentAndStability(
            targetRotation = sol0.rotation,
            prev1 = prev1,
            prev2 = prev2,
            dist = dist,
            overheld = overheld,
            actualProb = actualProb,
        ) && passesClearance(source, shooterVel, trajectoryInfo, sol0.flightTicks) &&
            passesCoverCheck(prediction.path, lead0 + sol0.flightTicks, overheld) &&
            (reqProb <= 0.0 || actualProb >= reqProb)
    }

    fun onShot() {
        AutoBowAiPrediction.onShot()
    }

    fun onBlockChange(pos: BlockPos, oldState: BlockState, newState: BlockState) {
        if (running) {
            history.onBlockChange(pos, oldState, newState, tick)
        }
        AutoBowAiPrediction.onBlockChange(pos, oldState, newState)
    }

    override fun onDisabled() {
        clearState()
    }

    private fun clearState() {
        history.clear()
        cachedPredictions.clear()
        immPosteriors.clear()
        immHistory.clear()
        aim1History.clear()
        aim2History.clear()
        cachedZeroAim = null
    }

    private fun predictionFor(target: Entity): CachedPrediction? {
        cachedPredictions[target.uuid]?.takeIf { it.tick == tick }?.let { return it }
        val kinematics = history.kinematics(target.uuid, player.uuid, tick) ?: return null
        val path = AutoBowMotionPredictor.predict(
            level = world,
            entity = target,
            kinematics = kinematics,
            shooterEye = player.eyePosition,
            immPosterior = immPosteriors[target.uuid],
        )
        return CachedPrediction(target.uuid, tick, path, kinematics).also { cachedPredictions[target.uuid] = it }
    }

    private fun recordImmSnapshot(targetId: UUID, path: AutoBowPredictedPath) {
        val pred4 = path.baseModePositionsAt(4) ?: return
        val pred8 = path.baseModePositionsAt(8) ?: return
        val deque = immHistory.getOrPut(targetId) { ArrayDeque(12) }
        if (deque.lastOrNull()?.tick == tick) {
            return
        }
        deque.addLast(ImmSnapshot(tick, pred4, pred8))
        while (deque.size > 10) {
            deque.removeFirst()
        }
    }

    private fun updateImmPosteriors() {
        val active = hashSetOf<UUID>()
        for (entity in world.players()) {
            val id = entity.uuid
            active.add(id)
            val deque = immHistory[id] ?: continue
            if (!history.isFreshPacket(id, tick)) {
                continue
            }
            val obs = entity.serverPosition
            var post = immPosteriors[id]
            for (snap in deque) {
                val dt = tick - snap.tick
                if (dt == 4) {
                    post = bayesianUpdate(post, snap.pred4, obs, sigma = 0.38, stay = 0.85, likFloor = 0.25)
                } else if (dt == 8) {
                    post = bayesianUpdate(post, snap.pred8, obs, sigma = 0.72, stay = 0.88, likFloor = 0.25)
                }
            }
            if (post != null) {
                immPosteriors[id] = post
            }
        }
        immPosteriors.keys.retainAll(active)
        immHistory.keys.retainAll(active)
    }

    private fun bayesianUpdate(
        current: DoubleArray?,
        preds: Array<Vec3>,
        obs: Vec3,
        sigma: Double,
        stay: Double,
        likFloor: Double,
    ): DoubleArray {
        val post = current ?: doubleArrayOf(0.46, 0.24, 0.30)
        val invTwoVar = 0.5 / (sigma * sigma)
        val ll = DoubleArray(3)
        var maxLl = Double.NEGATIVE_INFINITY
        for (m in 0 until 3) {
            val dx = preds[m].x - obs.x
            val dz = preds[m].z - obs.z
            ll[m] = -(dx * dx + dz * dz) * invTwoVar
            if (ll[m] > maxLl) {
                maxLl = ll[m]
            }
        }
        val base = doubleArrayOf(0.46, 0.24, 0.30)
        val next = DoubleArray(3)
        var sum = 0.0
        for (m in 0 until 3) {
            val prior = stay * post[m] + (1.0 - stay) * base[m]
            val lik = exp(ll[m] - maxLl)
            next[m] = prior * (likFloor + (1.0 - likFloor) * lik)
            sum += next[m]
        }
        if (sum > 1.0E-9) {
            for (m in 0 until 3) {
                next[m] /= sum
            }
        }
        return next
    }

    private fun shooterInheritedVelocity(trajectoryInfo: TrajectoryInfo): Vec3 {
        if (!trajectoryInfo.copiesPlayerVelocity || ModuleFreeze.running) {
            return Vec3.ZERO
        }
        val delta = player.deltaMovement
        return Vec3(delta.x, if (player.onGround()) 0.0 else delta.y, delta.z)
    }

    private fun recordAim1(targetId: UUID, targetTick: Int, rotation: Rotation) {
        aim1History.removeAll { it.targetTick < tick || (it.target == targetId && it.targetTick == targetTick) }
        aim1History.addLast(AimRecord(targetId, targetTick, rotation))
    }

    private fun aim1ForCurrentTick(targetId: UUID): Rotation? =
        aim1History.firstOrNull { it.target == targetId && it.targetTick == tick }?.rotation

    private fun recordAim2(targetId: UUID, targetTick: Int, rotation: Rotation) {
        aim2History.removeAll { it.targetTick < tick || (it.target == targetId && it.targetTick == targetTick) }
        aim2History.addLast(AimRecord(targetId, targetTick, rotation))
    }

    private fun aim2ForCurrentTick(targetId: UUID): Rotation? =
        aim2History.firstOrNull { it.target == targetId && it.targetTick == tick }?.rotation

    private fun zeroDelaySolution(
        target: Entity,
        prediction: CachedPrediction,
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
            path = prediction.path,
            lead = lead0,
            trajectoryInfo = trajectoryInfo,
            clearMode = AutoBowClearMode.ANY,
        )
        return AutoBowArrowSolver.solveBestAim(world, player, request)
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
            spread = AutoBowArrowSolver.SHOOT_SPREAD,
        )
        return AutoBowArrowSolver.spreadClearance(world, player, curQuery) >= CLEAR_FULL
    }

    private fun passesCoverCheck(path: AutoBowPredictedPath, arrivalTick: Double, overheld: Int): Boolean {
        if (path.isStatic || overheld >= 6) {
            return true
        }
        val eye = player.eyePosition
        val visWeight = path.visibleModeWeight(arrivalTick) { point ->
            AutoBowArrowSolver.isSightClear(world, player, eye, point)
        }
        return visWeight >= 0.35
    }
}
