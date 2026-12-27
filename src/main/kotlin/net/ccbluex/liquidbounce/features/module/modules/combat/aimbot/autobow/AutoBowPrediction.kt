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
import net.ccbluex.liquidbounce.features.module.modules.render.debug.DebugCollection
import net.ccbluex.liquidbounce.features.module.modules.render.debug.DebuggedPoint
import net.ccbluex.liquidbounce.features.module.modules.render.debug.debugGeometry
import net.ccbluex.liquidbounce.render.engine.type.Color4b
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.entity.PlayerSimulationCache
import net.ccbluex.liquidbounce.utils.entity.getEyePositionAt
import net.ccbluex.liquidbounce.utils.entity.pingTicks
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

internal class AutoBowAimCandidate(
    val rotation: Rotation,
    val hitProbability: Double,
)

internal class AutoBowCodeSnapshot(
    val path: AutoBowPredictedPath,
    val kinematics: AutoBowMotionKinematics,
    val isFreshPacket: Boolean,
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

    private val history = AutoBowMotionHistory()
    val motionHistory: AutoBowMotionHistory get() = history
    private val immTracker = AutoBowImmTracker()
    private val shotGate = AutoBowShotGate()
    private val cachedPredictions = hashMapOf<UUID, CachedPrediction>()

    var tick = 0
        private set

    @Suppress("unused")
    private val historyHandler = handler<RotationUpdateEvent>(priority = EventPriorityConvention.FIRST_PRIORITY) {
        tick++
        cachedPredictions.clear()
        history.record(world, tick)
        immTracker.update(world, history, tick)
    }

    @Suppress("unused")
    private val worldChangeHandler = handler<WorldChangeEvent> {
        clearState()
    }

    fun canPredict(target: Entity): Boolean = target is Player &&
        !target.isPassenger &&
        !target.isFallFlying &&
        !history.isHovering(target.uuid)

    fun codeSnapshot(target: Entity): AutoBowCodeSnapshot? {
        if (!running || !canPredict(target)) {
            return null
        }
        val cached = predictionFor(target) ?: return null
        immTracker.recordSnapshot(target.uuid, tick, cached.path)
        return AutoBowCodeSnapshot(
            path = cached.path,
            kinematics = cached.kinematics,
            isFreshPacket = history.isFreshPacket(target.uuid, tick),
        )
    }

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
        val shooterVel = shotGate.shooterInheritedVelocity(trajectoryInfo)
        val request = AutoBowArrowRequest(
            source = sourcePos,
            shooterVelocity = shooterVel,
            path = prediction.path,
            lead = lead,
            trajectoryInfo = trajectoryInfo,
            clearMode = clearMode,
        )
        val sol = AutoBowArrowSolver.solveBestAim(world, player, request) ?: return null
        if (delay == AutoBowAimbotFeature.AIM_DELAY) {
            immTracker.recordSnapshot(target.uuid, tick, prediction.path)
            shotGate.recordAim1(target.uuid, tick, tick + 1, sol.rotation)
            val lead2 = AutoBowMotionPredictor.leadTicks(prediction.kinematics, 2, player.pingTicks)
            val ownPos2 = PlayerSimulationCache.extrapolate(player, 2).getPositionInTicks(0.0)
            val req2 = AutoBowArrowRequest(
                source = player.getEyePositionAt(ownPos2).subtract(0.0, 0.1, 0.0),
                shooterVelocity = shooterVel,
                path = prediction.path,
                lead = lead2,
                trajectoryInfo = trajectoryInfo,
                clearMode = AutoBowClearMode.ANY,
            )
            AutoBowArrowSolver.solveBestAim(world, player, req2)?.let { sol2 ->
                shotGate.recordAim2(target.uuid, tick, tick + 2, sol2.rotation)
            }
        } else if (delay == 0) {
            shotGate.recordZeroAim(target.uuid, tick, trajectoryInfo.initialVelocity, sol)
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
        return shotGate.shouldShoot(
            target = target,
            tick = tick,
            path = prediction.path,
            kinematics = prediction.kinematics,
            lead0 = lead0,
            trajectoryInfo = trajectoryInfo,
        )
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
        immTracker.clear()
        shotGate.clear()
    }

    private fun predictionFor(target: Entity): CachedPrediction? {
        cachedPredictions[target.uuid]?.takeIf { it.tick == tick }?.let { return it }
        val kinematics = history.kinematics(target.uuid, player.uuid, tick) ?: return null
        val path = AutoBowMotionPredictor.predict(
            level = world,
            entity = target,
            kinematics = kinematics,
            shooterEye = player.eyePosition,
            immPosterior = immTracker.posterior(target.uuid),
        )
        return CachedPrediction(target.uuid, tick, path, kinematics).also { cachedPredictions[target.uuid] = it }
    }
}
