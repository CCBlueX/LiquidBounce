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

import net.ccbluex.liquidbounce.config.types.group.ToggleableValueGroup
import net.ccbluex.liquidbounce.config.types.list.Tagged
import net.ccbluex.liquidbounce.event.events.BlockChangeEvent
import net.ccbluex.liquidbounce.event.events.DisconnectEvent
import net.ccbluex.liquidbounce.event.events.GameTickEvent
import net.ccbluex.liquidbounce.event.events.PacketEvent
import net.ccbluex.liquidbounce.event.events.WorldChangeEvent
import net.ccbluex.liquidbounce.event.events.WorldRenderEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.modules.combat.aimbot.ModuleAutoBow
import net.ccbluex.liquidbounce.features.module.modules.combat.aimbot.autobow.enshuu.EnshuuBallistics
import net.ccbluex.liquidbounce.features.module.modules.combat.aimbot.autobow.enshuu.EnshuuInferenceClient
import net.ccbluex.liquidbounce.features.module.modules.combat.aimbot.autobow.enshuu.EnshuuInferenceClient.DecisionQuery
import net.ccbluex.liquidbounce.features.module.modules.combat.aimbot.autobow.enshuu.EnshuuInferenceClient.DecisionResult
import net.ccbluex.liquidbounce.features.module.modules.combat.aimbot.autobow.enshuu.EnshuuInferenceClient.PredictionResult
import net.ccbluex.liquidbounce.features.module.modules.combat.aimbot.autobow.enshuu.EnshuuWorldSampler
import net.ccbluex.liquidbounce.render.WorldRenderEnvironment
import net.ccbluex.liquidbounce.render.drawBox
import net.ccbluex.liquidbounce.render.drawLinesWithWidth
import net.ccbluex.liquidbounce.render.engine.type.Color4b
import net.ccbluex.liquidbounce.render.renderEnvironment
import net.ccbluex.liquidbounce.render.utils.MutableVertexList
import net.ccbluex.liquidbounce.render.utils.lineStripAsLines
import net.ccbluex.liquidbounce.render.withPositionRelativeToCamera
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.entity.interpolateCurrentPosition
import net.ccbluex.liquidbounce.utils.entity.squaredBoxedDistanceTo
import net.ccbluex.liquidbounce.utils.kotlin.EventPriorityConvention
import net.ccbluex.liquidbounce.utils.render.trajectory.TrajectoryInfo
import net.minecraft.world.entity.EntityDimensions
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.BowItem
import net.minecraft.world.phys.Vec3
import java.io.IOException
import java.nio.file.Path
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Integrates Enshuu-Neo's real-time MTR + RL Decision inference service into [ModuleAutoBow].
 * Filtered target players (up to [maxBatchTargets], prioritized by distance) are predicted in a
 * single batched inference call every 250 ms (5 ticks), while the standard projectile solver
 * computes yaw/pitch and `SimulatedArrow` verifies wall/obstacle clearances.
 */
@Suppress("MagicNumber")
object AutoBowEnshuuFeature : ToggleableValueGroup(ModuleAutoBow, "EnshuuML", false) {

    enum class EnshuuGamemode(val id: Int, override val tag: String) : Tagged {
        PVP(0, "PvP"),
        SKYWARS(1, "SkyWars"),
        MURDER_MYSTERY(2, "MurderMystery"),
        BEDWARS(3, "BedWars"),
    }

    enum class AutoShootVerdict {
        USE_STANDARD,
        USE_STANDARD_TIMING_HITTABLE,
        WAIT,
        BLOCK,
        SHOOT,
    }

    data class AimEvaluation(
        val rotation: Rotation,
        val hittable: Boolean,
        val shouldShoot: Boolean,
        val selectedMode: Int,
        val impactFeetPos: Vec3,
    )

    private data class CachedPrediction(
        val targetId: Int,
        val predTick: Int,
        val prediction: PredictionResult,
    )

    private data class CachedDecision(
        val targetId: Int,
        val predTick: Int,
        val decision: DecisionResult,
    )

    private data class AimRenderState(
        val targetId: Int,
        val tick: Int,
        val predTick: Int,
        val prediction: PredictionResult,
        val selectedMode: Int,
        val solution: EnshuuBallistics.BallisticSolution,
        val shouldShoot: Boolean,
    )

    private data class EndpointSpec(
        val host: String,
        val port: Int,
        val useUnix: Boolean,
        val unixPath: String,
    )

    private data class TargetBatchInput(
        val targetId: Int,
        val targetMap: EnshuuInferenceClient.TargetMapInput,
        val targetDims: EntityDimensions,
        val targetPos: Vec3,
        val fallbackModeHint: Int?,
    )

    private val host by text("Host", "127.0.0.1")
    private val port by int("Port", EnshuuInferenceClient.DEFAULT_PORT, 1..65535)
    private val useUnixSocket by boolean("UseUnixSocket", false)
    private val unixSocketPath by text("UnixSocketPath", "/tmp/enshuu_infer.sock")
    private val gamemode by enumChoice("Gamemode", EnshuuGamemode.PVP)
    private val maxBatchTargets by int("MaxBatchTargets", 4, 1..16)
    private val useDecisionModel by boolean("UseDecisionModel", true)
    private val missPenalty by float("MissPenalty", 0.20f, 0.0f..0.30f)
    val fallbackToStandard by boolean("FallbackToStandard", true)
    private val renderPredictions by boolean("RenderPredictions", true)

    private const val BUNDLE_INTERVAL_TICKS = 5
    private const val MAX_CACHE_AGE_TICKS = 15
    private const val MAX_AIM_STATE_AGE_TICKS = 2
    private const val RECONNECT_BACKOFF_MS = 2000L

    private val sampler = EnshuuWorldSampler()
    private val tickBuffer = EnshuuInferenceClient.TickBuffer(20)
    private val worker = Executors.newSingleThreadExecutor { r ->
        Thread(r, "enshuu-inference-worker").apply { isDaemon = true }
    }
    private val inFlight = AtomicBoolean(false)

    // Worker-owned client socket state
    private var client: EnshuuInferenceClient? = null
    private var connectedEndpoint: EndpointSpec? = null
    @Volatile
    private var serverDecisionLoaded: Boolean = false
    @Volatile
    private var serverMaxBatch: Int = 0
    @Volatile
    private var nextReconnectAtMs: Long = 0L

    // Game-thread state & worker-published snapshots
    private var lastPredictTick: Int = -100
    private var lastPredictedTargetIds: Set<Int> = emptySet()
    @Volatile
    private var cachedPredictions: Map<Int, CachedPrediction> = emptyMap()
    @Volatile
    private var cachedDecisions: Map<Int, CachedDecision> = emptyMap()
    @Volatile
    private var latestAimState: AimRenderState? = null

    @Suppress("unused")
    private val packetHandler = handler<PacketEvent> { event ->
        sampler.onPacket(event)
    }

    @Suppress("unused")
    private val blockChangeHandler = handler<BlockChangeEvent> { event ->
        sampler.onBlockChange(event)
    }

    @Suppress("unused")
    private val worldChangeHandler = handler<WorldChangeEvent> {
        resetWorldState()
    }

    @Suppress("unused")
    private val disconnectHandler = handler<DisconnectEvent> {
        resetWorldState()
    }

    @Suppress("unused")
    private val tickHandler = handler<GameTickEvent>(priority = EventPriorityConvention.FIRST_PRIORITY) {
        val frame = sampler.captureTickFrame(world, player)
        tickBuffer.addFrame(frame.tick(), frame.players(), frame.entities())

        val holdingBow = player.mainHandItem.item is BowItem || player.offhandItem.item is BowItem
        if (!holdingBow) {
            latestAimState = null
            return@handler
        }

        val batchTargets = resolveBatchTargetPlayers()
        if (batchTargets.isEmpty()) {
            latestAimState = null
            return@handler
        }

        val curTick = sampler.currentTick
        val batchIds = batchTargets.mapTo(HashSet(batchTargets.size)) { it.id }
        val intervalElapsed = curTick - lastPredictTick >= BUNDLE_INTERVAL_TICKS
        val targetsChanged = batchIds != lastPredictedTargetIds
        if (!intervalElapsed && !targetsChanged) {
            return@handler
        }

        val nowMs = System.currentTimeMillis()
        if (nowMs < nextReconnectAtMs || !inFlight.compareAndSet(false, true)) {
            return@handler
        }

        lastPredictTick = curTick
        lastPredictedTargetIds = batchIds

        val sourcePos = player.eyePosition
        val currentDecisions = cachedDecisions
        val batchInputs = batchTargets.map { targetPlayer ->
            val tid = targetPlayer.id
            TargetBatchInput(
                targetId = tid,
                targetMap = sampler.sampleWorldAlignedMaps(world, targetPlayer, gamemode.id),
                targetDims = targetPlayer.dimensions,
                targetPos = AutoBowServerPositionTracker.uninterpolatedPosition(targetPlayer),
                fallbackModeHint = currentDecisions[tid]
                    ?.takeIf { it.decision.valid() }
                    ?.decision?.selectedShootMode(),
            )
        }
        val bowCooldownSec = if (player.isUsingItem && player.useItem.item is BowItem) {
            ((20 - player.ticksUsingItem).coerceAtLeast(0) / 20.0f)
        } else {
            1.0f
        }
        val wantDecision = useDecisionModel
        val mp = missPenalty
        val endpoint = EndpointSpec(host, port, useUnixSocket, unixSocketPath)

        worker.execute {
            try {
                val c = ensureClient(endpoint)
                val frames = tickBuffer.drainFrames()
                if (frames.isEmpty()) return@execute

                val effectiveBatch = if (serverMaxBatch > 0 && batchInputs.size > serverMaxBatch) {
                    batchInputs.take(serverMaxBatch)
                } else {
                    batchInputs
                }
                val inputById = effectiveBatch.associateBy { it.targetId }

                val predResp = c.predict(frames, effectiveBatch.map { it.targetMap }, false)
                val newPreds = LinkedHashMap<Int, CachedPrediction>(predResp.predictions().size)
                for (pred in predResp.predictions()) {
                    if (pred.valid()) {
                        newPreds[pred.targetId()] = CachedPrediction(pred.targetId(), curTick, pred)
                    }
                }
                if (newPreds.isEmpty()) return@execute

                cachedPredictions = newPreds

                if (wantDecision && serverDecisionLoaded) {
                    val queries = ArrayList<DecisionQuery>(newPreds.size)
                    for ((tid, cp) in newPreds) {
                        val input = inputById[tid] ?: continue
                        val pred = cp.prediction
                        val hintMode = input.fallbackModeHint ?: pred.topMode()
                        val extrap = EnshuuBallistics.createExtrapolation(
                            pred,
                            hintMode,
                            curTick,
                            curTick,
                            input.targetPos,
                        )
                        val est = EnshuuBallistics.estimateUnobstructedBallistics(
                            TrajectoryInfo.BOW_FULL_PULL,
                            sourcePos,
                            input.targetDims,
                            extrap,
                        )
                        val dtSec = est?.deltaTImpactSec ?: 0.5f
                        val ray = est?.rayDir ?: input.targetPos.subtract(sourcePos).let { d ->
                            if (d.lengthSqr() > 1e-6) d.normalize() else Vec3(0.0, 0.0, 1.0)
                        }
                        queries.add(
                            DecisionQuery(
                                tid,
                                dtSec,
                                ray.x.toFloat(),
                                ray.y.toFloat(),
                                ray.z.toFloat(),
                                bowCooldownSec,
                                mp,
                                true,
                            )
                        )
                    }
                    if (queries.isNotEmpty()) {
                        val decResp = c.decide(curTick, queries)
                        val newDecs = LinkedHashMap<Int, CachedDecision>(decResp.decisions().size)
                        for (dec in decResp.decisions()) {
                            newDecs[dec.targetId()] = CachedDecision(dec.targetId(), curTick, dec)
                        }
                        cachedDecisions = newDecs
                    }
                }
            } catch (_: IOException) {
                closeClientQuietly()
                nextReconnectAtMs = System.currentTimeMillis() + RECONNECT_BACKOFF_MS
            } catch (_: RuntimeException) {
                closeClientQuietly()
                nextReconnectAtMs = System.currentTimeMillis() + RECONNECT_BACKOFF_MS
            } finally {
                inFlight.set(false)
            }
        }
    }

    @Suppress("unused")
    private val renderHandler = handler<WorldRenderEvent> { event ->
        if (!renderPredictions) return@handler
        val curTick = sampler.currentTick
        val holdingBow = player.mainHandItem.item is BowItem || player.offhandItem.item is BowItem
        val active = latestAimState?.takeIf { curTick - it.tick <= MAX_CACHE_AGE_TICKS }

        if (!holdingBow && active == null) return@handler

        var renderedActive = false
        for (cp in cachedPredictions.values) {
            if (curTick - cp.predTick > MAX_CACHE_AGE_TICKS) continue
            val target = world.getEntity(cp.targetId) as? Player ?: continue

            if (active != null && cp.targetId == active.targetId) {
                renderEnshuuOverlay(
                    event = event,
                    target = target,
                    elapsedSec = ((curTick - active.predTick).coerceAtLeast(0)) / 20.0,
                    pred = active.prediction,
                    selectedMode = active.selectedMode,
                    verdictColor = verdictColorFor(active.solution.hittable, active.shouldShoot),
                    impactFeetPos = active.solution.impactFeetPos,
                )
                renderedActive = true
            } else {
                renderEnshuuOverlay(
                    event = event,
                    target = target,
                    elapsedSec = ((curTick - cp.predTick).coerceAtLeast(0)) / 20.0,
                    pred = cp.prediction,
                    selectedMode = resolvePreferredMode(cp.targetId, curTick, cp.prediction),
                    verdictColor = Color4b(255, 210, 0, 235),
                    impactFeetPos = null,
                )
            }
        }

        if (active != null && !renderedActive) {
            val target = world.getEntity(active.targetId) as? Player ?: return@handler
            renderEnshuuOverlay(
                event = event,
                target = target,
                elapsedSec = ((curTick - active.predTick).coerceAtLeast(0)) / 20.0,
                pred = active.prediction,
                selectedMode = active.selectedMode,
                verdictColor = verdictColorFor(active.solution.hittable, active.shouldShoot),
                impactFeetPos = active.solution.impactFeetPos,
            )
        }
    }

    private fun resolvePreferredMode(targetId: Int, curTick: Int, pred: PredictionResult): Int {
        val cd = cachedDecisions[targetId]
        val validDec = cd != null
            && curTick - cd.predTick <= MAX_CACHE_AGE_TICKS
            && cd.decision.valid()
        return if (useDecisionModel && validDec) cd!!.decision.selectedShootMode() else pred.topMode()
    }

    /**
     * Solves aiming rotation and verifies exact `SimulatedArrow` obstacle clearance for [target].
     * Returns `null` when Enshuu should fall back to standard aiming.
     */
    fun solveAimForTarget(
        trajectoryInfo: TrajectoryInfo,
        target: LivingEntity,
        throughWalls: Boolean,
    ): AimEvaluation? {
        if (!enabled || target !is Player) return null

        val cp = cachedPredictions[target.id] ?: return null
        val curTick = sampler.currentTick
        if (curTick - cp.predTick > MAX_CACHE_AGE_TICKS) {
            return null
        }

        val cd = cachedDecisions[target.id]
        val validDec = cd != null
            && curTick - cd.predTick <= MAX_CACHE_AGE_TICKS
            && cd.decision.valid()
        val selectedMode = if (useDecisionModel && validDec) {
            cd.decision.selectedShootMode()
        } else {
            cp.prediction.topMode()
        }

        val extrapolation = EnshuuBallistics.createExtrapolation(
            cp.prediction,
            selectedMode,
            curTick,
            cp.predTick,
            AutoBowServerPositionTracker.uninterpolatedPosition(target),
            leadTicks = AutoBowServerPositionTracker.releaseLeadTicks(target),
        )
        val solution = EnshuuBallistics.solveAndVerify(
            world = world,
            sourcePos = player.eyePosition,
            trajectoryInfo = trajectoryInfo,
            targetDimensions = target.dimensions,
            extrapolation = extrapolation,
            allowThroughWallsPreAim = throughWalls,
        ) ?: return null

        val shouldShootNow = solution.hittable && if (useDecisionModel && serverDecisionLoaded) {
            player.ticksUsingItem >= 20 && validDec && cd.decision.shouldShoot()
        } else {
            true
        }

        latestAimState = AimRenderState(
            targetId = target.id,
            tick = curTick,
            predTick = cp.predTick,
            prediction = cp.prediction,
            selectedMode = selectedMode,
            solution = solution,
            shouldShoot = shouldShootNow,
        )

        return AimEvaluation(
            rotation = solution.rotation,
            hittable = solution.hittable,
            shouldShoot = shouldShootNow,
            selectedMode = selectedMode,
            impactFeetPos = solution.impactFeetPos,
        )
    }

    fun evaluateAutoShoot(target: LivingEntity?, ticksUsingBow: Int): AutoShootVerdict {
        if (!enabled || target !is Player) {
            return AutoShootVerdict.USE_STANDARD
        }

        val state = latestAimState
        val curTick = sampler.currentTick
        if (state == null || state.targetId != target.id || curTick - state.tick > MAX_AIM_STATE_AGE_TICKS) {
            return if (fallbackToStandard) AutoShootVerdict.USE_STANDARD else AutoShootVerdict.BLOCK
        }

        if (!state.solution.hittable) {
            return AutoShootVerdict.BLOCK
        }

        if (!useDecisionModel || !serverDecisionLoaded) {
            return AutoShootVerdict.USE_STANDARD_TIMING_HITTABLE
        }

        if (ticksUsingBow < 20) {
            return AutoShootVerdict.WAIT
        }

        val cd = cachedDecisions[target.id]
        val validDec = cd != null
            && curTick - cd.predTick <= MAX_CACHE_AGE_TICKS
            && cd.decision.valid()
        if (!validDec) {
            return AutoShootVerdict.WAIT
        }

        return if (cd!!.decision.shouldShoot()) AutoShootVerdict.SHOOT else AutoShootVerdict.WAIT
    }

    fun onBowShotReleased() {
        if (!enabled || !ModuleAutoBow.running) return
        val tick = sampler.currentTick
        val tid = latestAimState?.targetId
            ?: AutoBowAimbotFeature.targetTracker.target?.id
            ?: lastPredictedTargetIds.firstOrNull()
            ?: -1
        worker.execute {
            try {
                val c = client
                if (c != null && c.isOpen) {
                    c.notifyShot(tick, tid)
                }
            } catch (_: IOException) {
                closeClientQuietly()
            } catch (_: RuntimeException) {
                closeClientQuietly()
            }
        }
    }

    fun onModuleDisabled() {
        resetWorldState()
        worker.execute { closeClientQuietly() }
    }

    override fun onDisabled() {
        onModuleDisabled()
        super.onDisabled()
    }

    private fun resetWorldState() {
        sampler.reset()
        tickBuffer.clear()
        lastPredictTick = -100
        lastPredictedTargetIds = emptySet()
        cachedPredictions = emptyMap()
        cachedDecisions = emptyMap()
        latestAimState = null
        worker.execute {
            try {
                val c = client
                if (c != null && c.isOpen) {
                    c.reset(-1)
                }
            } catch (_: IOException) {
                closeClientQuietly()
            } catch (_: RuntimeException) {
                closeClientQuietly()
            }
        }
    }

    private fun resolveBatchTargetPlayers(): List<Player> {
        val tracker = AutoBowAimbotFeature.targetTracker
        val limit = if (serverMaxBatch > 0) minOf(maxBatchTargets, serverMaxBatch) else maxBatchTargets
        return tracker.targets()
            .filterIsInstance<Player>()
            .sortedBy { it.squaredBoxedDistanceTo(player) }
            .take(limit)
    }

    private fun ensureClient(spec: EndpointSpec): EnshuuInferenceClient {
        val current = client
        if (current != null && current.isOpen && connectedEndpoint == spec) {
            return current
        }
        closeClientQuietly()
        val created = if (spec.useUnix) {
            EnshuuInferenceClient.connectUnix(Path.of(spec.unixPath))
        } else {
            EnshuuInferenceClient.connectTcp(spec.host, spec.port)
        }
        val pong = created.ping()
        serverDecisionLoaded = pong.decisionLoaded()
        serverMaxBatch = pong.maxBatch()
        client = created
        connectedEndpoint = spec
        return created
    }

    private fun closeClientQuietly() {
        try {
            client?.close()
        } catch (_: IOException) {
        } finally {
            client = null
            connectedEndpoint = null
            serverDecisionLoaded = false
            serverMaxBatch = 0
        }
    }
}

private fun verdictColorFor(hittable: Boolean, shouldShoot: Boolean): Color4b = when {
    !hittable -> Color4b(235, 50, 50, 235)
    shouldShoot -> Color4b(0, 230, 80, 235)
    else -> Color4b(255, 210, 0, 235)
}

@Suppress("LongParameterList")
private fun renderEnshuuOverlay(
    event: WorldRenderEvent,
    target: Player,
    elapsedSec: Double,
    pred: PredictionResult,
    selectedMode: Int,
    verdictColor: Color4b,
    impactFeetPos: Vec3?,
) {
    if (target.isRemoved || !target.isAlive) return

    event.renderEnvironment {
        val liveTargetPos = target.interpolateCurrentPosition(event.partialTicks)

        for (mode in 0 until pred.numModes()) {
            if (mode == selectedMode) continue
            val prob = pred.modeProbs()[mode].coerceIn(0f, 1f)
            val alpha = (35 + (200f * prob)).toInt().coerceIn(25, 235)
            val color = Color4b(160, 200, 255, alpha)
            drawModeTrajectory(pred, mode, elapsedSec, liveTargetPos, color.argb, width = 1.0f)
        }

        drawModeTrajectory(pred, selectedMode, elapsedSec, liveTargetPos, verdictColor.argb, width = 2.5f)

        if (impactFeetPos != null) {
            withPositionRelativeToCamera(impactFeetPos) {
                drawBox(
                    target.dimensions.makeBoundingBox(Vec3.ZERO),
                    faceColor = Color4b(verdictColor.r, verdictColor.g, verdictColor.b, 55),
                    outlineColor = Color4b(verdictColor.r, verdictColor.g, verdictColor.b, 220),
                )
            }
        }
    }
}

@Suppress("MagicNumber", "LongParameterList")
private fun WorldRenderEnvironment.drawModeTrajectory(
    pred: PredictionResult,
    mode: Int,
    elapsedSec: Double,
    liveTargetPos: Vec3,
    argb: Int,
    width: Float,
) {
    val baseOff = pred.interpolateModeOffset(mode, elapsedSec)
    val steps = 20
    val points = ArrayList<Vec3>(steps + 1)
    for (i in 0..steps) {
        val dt = i * 0.125
        val off = pred.interpolateModeOffset(mode, elapsedSec + dt)
        points.add(
            Vec3(
                liveTargetPos.x + (off[0] - baseOff[0]),
                liveTargetPos.y + (off[1] - baseOff[1]),
                liveTargetPos.z + (off[2] - baseOff[2]),
            )
        )
    }
    withPositionRelativeToCamera(liveTargetPos) {
        val vertices = MutableVertexList(points.size).addAllRelative(points, liveTargetPos).lineStripAsLines()
        drawLinesWithWidth(argb, width, vertices)
    }
}
