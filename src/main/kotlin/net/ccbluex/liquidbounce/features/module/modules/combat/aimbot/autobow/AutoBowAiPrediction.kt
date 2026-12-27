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

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import net.ccbluex.agent.simulation.PositionExtrapolation
import net.ccbluex.liquidbounce.config.types.group.ToggleableValueGroup
import net.ccbluex.liquidbounce.config.types.list.Tagged
import net.ccbluex.liquidbounce.deeplearn.DeepLearningEngine
import net.ccbluex.liquidbounce.deeplearn.motion.MotionModel
import net.ccbluex.liquidbounce.deeplearn.motion.MotionScene
import net.ccbluex.liquidbounce.deeplearn.motion.PlayerHistory
import net.ccbluex.liquidbounce.deeplearn.motion.PredictedMotion
import net.ccbluex.liquidbounce.deeplearn.motion.ShotState
import net.ccbluex.liquidbounce.event.events.NotificationEvent
import net.ccbluex.liquidbounce.event.events.PacketEvent
import net.ccbluex.liquidbounce.event.events.RotationUpdateEvent
import net.ccbluex.liquidbounce.event.events.TransferOrigin
import net.ccbluex.liquidbounce.event.events.WorldChangeEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.event.tickHandler
import net.ccbluex.liquidbounce.event.tickUntil
import net.ccbluex.liquidbounce.features.module.modules.combat.aimbot.ModuleAutoBow
import net.ccbluex.liquidbounce.features.module.modules.render.debug.DebugCollection
import net.ccbluex.liquidbounce.features.module.modules.render.debug.DebuggedPoint
import net.ccbluex.liquidbounce.features.module.modules.render.debug.debugGeometry
import net.ccbluex.liquidbounce.lang.translation
import net.ccbluex.liquidbounce.render.engine.type.Color4b
import net.ccbluex.liquidbounce.utils.client.InteractionTracker
import net.ccbluex.liquidbounce.utils.client.chat
import net.ccbluex.liquidbounce.utils.client.logger
import net.ccbluex.liquidbounce.utils.client.markAsError
import net.ccbluex.liquidbounce.utils.client.notification
import net.ccbluex.liquidbounce.utils.collection.ExpiringList.Companion.ExpiringList
import net.ccbluex.liquidbounce.utils.entity.pingTicks
import net.ccbluex.liquidbounce.utils.entity.serverPosition
import net.ccbluex.liquidbounce.utils.kotlin.EventPriorityConvention
import net.ccbluex.liquidbounce.utils.math.minus
import net.ccbluex.liquidbounce.utils.math.plus
import net.ccbluex.liquidbounce.utils.render.trajectory.TrajectoryInfo
import net.minecraft.SharedConstants
import net.minecraft.core.BlockPos
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.BowItem
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.Vec3
import java.util.UUID

private const val SHOT_TTL = 200

internal object AutoBowAiPrediction : ToggleableValueGroup(AutoBowAimbotFeature, "AIPrediction", false) {

    enum class GameMode(override val tag: String) : Tagged {
        PVP("PvP"),
        SKY_WARS("SkyWars"),
        MURDER_MYSTERY("MurderMystery"),
        BED_WARS("BedWars"),
    }

    class TargetMotion(
        val target: UUID,
        val tick: Int,
        val motion: PredictedMotion,
        val originPos: Vec3? = null,
    )

    private val gameMode by enumChoice("GameMode", GameMode.PVP)

    private val worker = Dispatchers.Default.limitedParallelism(1)
    private val model by lazy {
        DeepLearningEngine.modelsFolder.resolve("player_motion.pt").inputStream().use(::MotionModel)
    }

    private val history = PlayerHistory()
    private val shots = ExpiringList<UUID>()
    private val shotGate = AutoBowAiShotGate()
    private val skillTracker = AutoBowAiSkillTracker()

    var tick = 0
        private set
    var targetMotion: TargetMotion? = null

    private val drawLeft
        get() = if (player.useItem.item is BowItem) {
            (1.0 - InteractionTracker.ticksUsingItem / BowItem.MAX_DRAW_DURATION.toDouble()).coerceAtLeast(0.0)
        } else {
            1.0
        }

    @Suppress("unused")
    private val historyHandler = handler<RotationUpdateEvent>(priority = EventPriorityConvention.FIRST_PRIORITY) {
        tick++
        history.record(world)
        skillTracker.update(world, tick)
    }

    @Suppress("unused")
    private val packetHandler = handler<PacketEvent> { event ->
        if (event.origin == TransferOrigin.INCOMING) {
            history.handle(event.packet)
        }
    }

    @Suppress("unused")
    private val worldChangeHandler = handler<WorldChangeEvent> {
        clearState()
    }

    @Suppress("unused")
    private val repeatable = tickHandler {
        val target = AutoBowAimbotFeature.targetTracker.target ?: return@tickHandler
        if (!DeepLearningEngine.isInitialized || !isPredictable(target) || history.contiguousTicks(target.uuid) < 41) {
            return@tickHandler
        }

        val start = tick
        val startPos = target.serverPosition
        val arrows = shots.filter { it.value == target.uuid }
        val scene = MotionScene(
            target = target.uuid,
            ticks = history.ticks,
            surroundings = history.surroundings(world, target.uuid),
            gameMode = gameMode.ordinal,
            shot = ShotState(
                shooter = player.position(),
                secondsSinceArrow = (SHOT_TTL - (arrows.lastOrNull()?.let(shots::timeToDie) ?: 0)) /
                    SharedConstants.TICKS_PER_SECOND.toDouble(),
                arrows = arrows.size,
                drawLeft = drawLeft,
                tick = tick,
                delay = history.packetAge(target.uuid) + AutoBowAimbotFeature.AIM_DELAY + player.pingTicks,
            ),
            memory = targetMotion?.takeIf { it.target == target.uuid }?.motion?.memory,
        )
        val answer = async(worker) { runCatching { model.predict(scene) } }
        tickUntil { answer.isCompleted }
        val motion = answer.await().getOrElse {
            logger.error("Failed to predict a player's motion", it)
            notification(
                ModuleAutoBow.name,
                ModuleAutoBow.message("predictionFailed"),
                NotificationEvent.Severity.ERROR,
            )
            enabled = false
            return@tickHandler
        }

        targetMotion = TargetMotion(target.uuid, start, motion, startPos)
        val refreshTicks = if (drawLeft <= 0.45) 1 else 2
        tickUntil {
            !running ||
                tick - start >= refreshTicks ||
                AutoBowAimbotFeature.targetTracker.target?.uuid != target.uuid ||
                scene.shot.drawLeft > 0.0 && drawLeft == 0.0
        }
    }

    fun aimSolution(
        target: LivingEntity,
        trajectoryInfo: TrajectoryInfo,
        eyePos: Vec3,
        delay: Int,
        clearMode: AutoBowClearMode,
    ): AutoBowAiAimSolution? {
        val predicted = targetMotion(target) ?: return null
        val mixture = predicted.motion.mixture ?: return null
        if (delay == 0 && clearMode == AutoBowClearMode.ANY) {
            shotGate.cachedZero(target.uuid, tick, trajectoryInfo.initialVelocity)?.let { return it }
        }
        val codeSnap = AutoBowPrediction.codeSnapshot(target)
        val shooterState = AutoBowAiShooterState.create(world, player, trajectoryInfo, eyePos)
        val codeLead = codeSnap?.let {
            AutoBowMotionPredictor.leadTicks(it.kinematics, delay, player.pingTicks)
        } ?: 0.0
        val packetLag = codeSnap?.kinematics?.stats?.effectiveAge ?: history.packetAge(target.uuid).toDouble()
        val request = AutoBowAiAimRequest(
            shooterState = shooterState,
            targetMixture = AutoBowAiTargetMixture(
                enemyPos = target.serverPosition,
                originPos = predicted.originPos,
                targetHeight = target.dimensions.height.toDouble(),
                mixture = mixture,
                age = (tick - predicted.tick).toDouble(),
                totalLead = packetLag + delay + player.pingTicks + 0.5,
            ),
            clearMode = clearMode,
            codeSnapshot = codeSnap,
            codeLead = codeLead,
            codeSkill = skillTracker.codeSkill(target.uuid),
        )
        val solution = AutoBowAiAimSolver.solve(request) ?: return null
        if (delay == AutoBowAimbotFeature.AIM_DELAY && codeSnap != null) {
            skillTracker.recordSnapshot(target, tick, predicted, codeSnap)
        }
        shotGate.recordTracking(
            player = player,
            target = target,
            tick = tick,
            delay = delay,
            shooterState = shooterState,
            solution = solution,
        )
        return solution
    }

    fun motion(target: Entity, delay: Int): PositionExtrapolation {
        val predicted = targetMotion(target) ?: return AutoBowPrediction.motion(target, delay)
        val motion = predicted.motion
        val age = (tick - predicted.tick).toDouble()
        val origin = target.serverPosition - motion.offsetAt(age)
        val lead = age + history.packetAge(target.uuid) + delay + player.pingTicks

        debugGeometry("Path") {
            DebugCollection((0..60).map { DebuggedPoint(origin + motion.offsetAt(lead + it), Color4b.GREEN, 0.05) })
        }

        return PositionExtrapolation { ticks -> origin + motion.offsetAt(lead + ticks) }
    }

    fun shouldShoot(target: Entity): Boolean {
        if (player.useItem.item !is BowItem) {
            return true
        }
        val predicted = targetMotion(target) ?: return true
        if (!predicted.motion.shouldShoot) {
            return false
        }
        val overheld = (player.ticksUsingItem - AutoBowAutoShootFeature.chargedTicks).coerceAtLeast(0)
        return shotGate.shouldShoot(target.uuid, tick, overheld)
    }

    fun onShot() {
        shotGate.onShot()
        if (running) {
            AutoBowAimbotFeature.targetTracker.target?.let { shots.add(it.uuid, SHOT_TTL) }
        }
    }

    fun onBlockChange(pos: BlockPos, oldState: BlockState, newState: BlockState) {
        if (running) {
            history.handleBlockChange(pos, oldState, newState)
        }
    }

    override fun onEnabled() {
        if (!DeepLearningEngine.isInitialized) {
            chat(markAsError(translation("liquidbounce.unsupportedDeepLearning")))
        }
    }

    override fun onDisabled() {
        clearState()
    }

    private fun clearState() {
        history.clear()
        shots.clear()
        targetMotion = null
        shotGate.reset()
        skillTracker.reset()
    }

    private fun isPredictable(target: Entity) = target is Player && !target.isPassenger && !target.isFallFlying &&
        !history.isHovering(target.uuid)

    fun targetMotion(target: Entity) = targetMotion?.takeIf {
        running && it.target == target.uuid && isPredictable(target) &&
            tick - it.tick < minOf(16, history.contiguousTicks(target.uuid))
    }
}
