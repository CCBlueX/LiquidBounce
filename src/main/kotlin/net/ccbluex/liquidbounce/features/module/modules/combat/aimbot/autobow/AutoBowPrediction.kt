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
import net.ccbluex.liquidbounce.event.events.GameTickEvent
import net.ccbluex.liquidbounce.event.events.NotificationEvent
import net.ccbluex.liquidbounce.event.events.PacketEvent
import net.ccbluex.liquidbounce.event.events.TransferOrigin
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.event.tickHandler
import net.ccbluex.liquidbounce.event.tickUntil
import net.ccbluex.liquidbounce.features.module.modules.combat.aimbot.ModuleAutoBow
import net.ccbluex.liquidbounce.features.module.modules.render.debug.DebugCollection
import net.ccbluex.liquidbounce.features.module.modules.render.debug.DebuggedPoint
import net.ccbluex.liquidbounce.features.module.modules.render.debug.debugGeometry
import net.ccbluex.liquidbounce.lang.translation
import net.ccbluex.liquidbounce.render.engine.type.Color4b
import net.ccbluex.liquidbounce.utils.client.chat
import net.ccbluex.liquidbounce.utils.client.logger
import net.ccbluex.liquidbounce.utils.client.markAsError
import net.ccbluex.liquidbounce.utils.client.notification
import net.ccbluex.liquidbounce.utils.collection.ExpiringList.Companion.ExpiringList
import net.ccbluex.liquidbounce.utils.entity.PlayerSimulationCache
import net.ccbluex.liquidbounce.utils.entity.pingTicks
import net.ccbluex.liquidbounce.utils.entity.serverPosition
import net.ccbluex.liquidbounce.utils.kotlin.EventPriorityConvention
import net.ccbluex.liquidbounce.utils.math.minus
import net.ccbluex.liquidbounce.utils.math.plus
import net.minecraft.SharedConstants
import net.minecraft.core.BlockPos
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.BowItem
import net.minecraft.world.level.block.state.BlockState
import java.util.UUID

private const val SHOT_TTL = 200

internal object AutoBowPrediction : ToggleableValueGroup(AutoBowAimbotFeature, "AIPrediction", false) {

    enum class GameMode(override val tag: String) : Tagged {
        PVP("PvP"),
        SKY_WARS("SkyWars"),
        MURDER_MYSTERY("MurderMystery"),
        BED_WARS("BedWars"),
    }

    class TargetMotion(val target: UUID, val tick: Int, val motion: PredictedMotion)

    private val gameMode by enumChoice("GameMode", GameMode.PVP)

    private val worker = Dispatchers.Default.limitedParallelism(1)
    private val model by lazy {
        DeepLearningEngine.modelsFolder.resolve("player_motion.pt").inputStream().use(::MotionModel)
    }

    private val history = PlayerHistory()
    private val shots = ExpiringList<UUID>()

    var tick = 0
        private set
    var targetMotion: TargetMotion? = null

    private val drawLeft
        get() = if (player.useItem.item is BowItem) {
            (1.0 - player.ticksUsingItem / BowItem.MAX_DRAW_DURATION.toDouble()).coerceAtLeast(0.0)
        } else {
            1.0
        }

    @Suppress("unused")
    private val historyHandler = handler<GameTickEvent>(priority = EventPriorityConvention.FIRST_PRIORITY) {
        tick++
        history.record(world)
    }

    @Suppress("unused")
    private val packetHandler = handler<PacketEvent> { event ->
        if (event.origin == TransferOrigin.INCOMING) {
            history.handle(event.packet)
        }
    }

    @Suppress("unused")
    private val repeatable = tickHandler {
        val target = AutoBowAimbotFeature.targetTracker.target ?: return@tickHandler
        if (!DeepLearningEngine.isInitialized || !isPredictable(target) || history.contiguousTicks(target.uuid) < 41) {
            return@tickHandler
        }

        val start = tick
        val scene = scene(target)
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

        targetMotion = TargetMotion(target.uuid, start, motion)
        tickUntil { !running || tick - start >= 4 || scene.shot.drawLeft > 0.0 && drawLeft == 0.0 }
    }

    fun motion(target: Entity, delay: Int): PositionExtrapolation {
        val predicted = targetMotion(target) ?: return PlayerSimulationCache.extrapolate(target, delay)
        val motion = predicted.motion
        val age = (tick - predicted.tick).toDouble()
        val origin = target.serverPosition - motion.offsetAt(age)
        val lead = age + leadTicks(target, delay)

        debugGeometry("Path") {
            DebugCollection((0..60).map { DebuggedPoint(origin + motion.offsetAt(lead + it), Color4b.GREEN, 0.05) })
        }

        return PositionExtrapolation { ticks -> origin + motion.offsetAt(lead + ticks) }
    }

    fun shouldShoot(target: Entity) =
        player.useItem.item !is BowItem || targetMotion(target)?.motion?.shouldShoot ?: true

    fun onShot() {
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
        history.clear()
        shots.clear()
        targetMotion = null
    }

    private fun isPredictable(target: Entity) = target is Player && !target.isPassenger && !target.isFallFlying &&
        !history.isHovering(target.uuid)

    private fun targetMotion(target: Entity) = targetMotion?.takeIf {
        running && it.target == target.uuid && isPredictable(target) &&
            tick - it.tick < minOf(16, history.contiguousTicks(target.uuid))
    }

    private fun leadTicks(target: Entity, delay: Int) = history.packetAge(target.uuid) + delay + player.pingTicks

    private fun scene(target: Entity): MotionScene {
        val arrows = shots.filter { it.value == target.uuid }

        return MotionScene(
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
                delay = leadTicks(target, AutoBowAimbotFeature.AIM_DELAY),
            ),
            memory = targetMotion?.takeIf { it.target == target.uuid }?.motion?.memory,
        )
    }
}
