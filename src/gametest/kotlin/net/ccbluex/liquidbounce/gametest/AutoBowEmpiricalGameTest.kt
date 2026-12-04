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
package net.ccbluex.liquidbounce.gametest

import net.ccbluex.agent.simulation.PositionExtrapolation
import net.ccbluex.gametest.harness.GameTestScope
import net.ccbluex.gametest.harness.SingleplayerGameTest
import net.ccbluex.liquidbounce.features.module.modules.combat.aimbot.ModuleAutoBow
import net.ccbluex.liquidbounce.features.module.modules.combat.aimbot.autobow.AutoBowAimbotFeature
import net.ccbluex.liquidbounce.features.module.modules.combat.aimbot.autobow.AutoBowAutoShootFeature
import net.ccbluex.liquidbounce.features.module.modules.combat.aimbot.autobow.AutoBowEnshuuFeature
import net.ccbluex.liquidbounce.features.module.modules.combat.aimbot.autobow.AutoBowServerPositionTracker
import net.ccbluex.liquidbounce.features.module.modules.combat.aimbot.autobow.enshuu.EnshuuBallistics
import net.ccbluex.liquidbounce.features.module.modules.combat.aimbot.autobow.enshuu.EnshuuInferenceClient
import net.ccbluex.liquidbounce.utils.aiming.RotationManager
import net.ccbluex.liquidbounce.utils.aiming.RotationsValueGroup
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.kotlin.Priority
import net.ccbluex.liquidbounce.utils.render.trajectory.TrajectoryInfo
import net.minecraft.core.BlockPos
import net.minecraft.server.MinecraftServer
import net.minecraft.world.entity.EntityDimensions
import net.minecraft.world.entity.EntityTypes
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.projectile.ProjectileUtil
import net.minecraft.world.entity.projectile.arrow.Arrow
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.phys.Vec3
import kotlin.math.abs
import kotlin.math.max

private const val EMP_PLATFORM_Y = 16
private const val EMP_MAX_FLIGHT_TICKS = 100

private data class OrthoSpec(
    val name: String,
    val distanceZ: Double,
    val speedX: Double,
    val instantRotation: Boolean,
    val useEnshuuBallistics: Boolean,
)

private data class OrthogonalShotCapture(
    val serverRotation: Rotation,
    val targetRotation: Rotation,
    val chargeTicks: Int,
    val serverPos: Vec3,
    val clientLagX: Double,
)

/**
 * Replicates two empirical AutoBow issues end-to-end so before/after fixes can be measured directly:
 * 1. Target selection between two standing targets in line (front vs back).
 * 2. Shooting an orthogonally moving target through the real ModuleAutoBow + RotationManager +
 *    AutoBowAutoShootFeature + client-server entity sync pipeline (and EnshuuBallistics).
 */
class AutoBowEmpiricalGameTest : SingleplayerGameTest({
    context.restoring(ModuleAutoBow) {
        run("time set noon")
        run("difficulty easy")
        run("gamemode survival $playerName")
        run("attribute $playerName minecraft:fall_damage_multiplier base set 0")
        awaitClient("survival mode") { it.player?.hasInfiniteMaterials() == false }

        val anchor = BlockPos(origin.x, origin.y + EMP_PLATFORM_Y, origin.z)
        buildPlatform(anchor)
        positionPlayer(anchor, yaw = 0.0f, pitch = 0.0f)
        giveBowAndArrows()

        val obs1Results = runObservation1DualStandingTargets(anchor)
        val obs2Results = runObservation2OrthogonalTarget(anchor)

        clearPlatform(anchor)
        logEmpiricalReport(obs1Results, obs2Results)

        val frontHits = obs1Results.count { it.pickedFront }
        check(frontHits == obs1Results.size) {
            "Observation 1 regression: only $frontHits/${obs1Results.size} picked FRONT target"
        }

        val obs2Hits = obs2Results.count { it.hit }
        check(obs2Hits == obs2Results.size) {
            val missed = obs2Results.filter { !it.hit }.joinToString { "${it.name} (latErr=${it.signedLateralError})" }
            "Observation 2 regression: only $obs2Hits/${obs2Results.size} hits; missed: $missed"
        }
    }
})

// ============================================================================
// OBSERVATION 1: Two standing targets in line (Front vs Back)
// ============================================================================

private fun GameTestScope.runObservation1DualStandingTargets(anchor: BlockPos): List<DualTargetCaseResult> {
    val results = mutableListOf<DualTargetCaseResult>()
    val shooterFeet = Vec3(anchor.x + 0.5, anchor.y.toDouble(), anchor.z + 0.5)

    // Test both default (Distance) and Direction priority, at straight & bow-elevated pitches
    data class DualSpec(
        val name: String,
        val frontZ: Double,
        val backZ: Double,
        val priority: String,
        val throughWalls: Boolean,
        val playerPitch: Float,
    )

    val specs = listOf(
        DualSpec("dist_default_10m_vs_20m_tw_true", 10.0, 20.0, "Type,Distance", true, 0.0f),
        DualSpec("dist_default_10m_vs_20m_tw_false", 10.0, 20.0, "Type,Distance", false, 0.0f),
        DualSpec("dist_default_4m_vs_15m_tw_false", 4.0, 15.0, "Type,Distance", false, 0.0f),
        DualSpec("dir_prio_10m_vs_20m_pitch_0", 10.0, 20.0, "Type,Direction", true, 0.0f),
        DualSpec("dir_prio_10m_vs_20m_pitch_-4", 10.0, 20.0, "Type,Direction", true, -4.0f),
        DualSpec("dir_prio_10m_vs_20m_pitch_-8", 10.0, 20.0, "Type,Direction", true, -8.0f),
        DualSpec("dir_prio_12m_vs_28m_pitch_-6", 12.0, 28.0, "Type,Direction", false, -6.0f),
    )

    for (spec in specs) {
        positionPlayer(anchor, yaw = 0.0f, pitch = spec.playerPitch)
        // Spawn BACK entity first so entity-list order favors BACK on ties!
        val backId = spawnStandingHusk(shooterFeet.add(0.0, 0.0, spec.backZ))
        val frontId = spawnStandingHusk(shooterFeet.add(0.0, 0.0, spec.frontZ))

        try {
            client {
                ModuleAutoBow.enabled = true
                AutoBowAimbotFeature.enabled = true
                AutoBowAutoShootFeature.enabled = false
                AutoBowEnshuuFeature.enabled = false
                AutoBowAimbotFeature.setChildValue("ThroughWalls", spec.throughWalls.toString())
                AutoBowAimbotFeature.targetTracker.setMultiEnumValue("Priority", spec.priority.split(","))
            }

            // Hold right-click for 20 ticks (full bow charge!) so 10m-28m targets are in range
            var selectedId: Int? = null
            input.holdKey { it.keyUse }
            try {
                ticks(20)
                selectedId = client { AutoBowAimbotFeature.targetTracker.target?.id }
            } finally {
                input.releaseKey { it.keyUse }
            }

            results += DualTargetCaseResult(
                name = spec.name,
                expectedFrontId = frontId,
                selectedId = selectedId,
                frontDistance = spec.frontZ,
                backDistance = spec.backZ,
            )

            client { ModuleAutoBow.enabled = false }
            ticks(2)
        } finally {
            removeEntity(frontId)
            removeEntity(backId)
        }
    }

    return results
}

// ============================================================================
// OBSERVATION 2: Orthogonally moving target (Real ModuleAutoBow + AutoShoot + EnshuuBallistics)
// ============================================================================

private fun GameTestScope.runObservation2OrthogonalTarget(anchor: BlockPos): List<OrthogonalShotResult> {
    val results = mutableListOf<OrthogonalShotResult>()
    val shooterFeet = Vec3(anchor.x + 0.5, anchor.y.toDouble(), anchor.z + 0.5)

    val specs = listOf(
        // Control: stationary target through exact same ModuleAutoBow + AutoShoot pipeline
        OrthoSpec(
            "control_stationary_18m_default_rot",
            18.0,
            0.0,
            instantRotation = false,
            useEnshuuBallistics = false,
        ),
        // Orthogonal sprint with default ModuleAutoBow (default smoothing + AutoShoot)
        OrthoSpec("ortho_sprint_12m_default_rot", 12.0, 0.28, instantRotation = false, useEnshuuBallistics = false),
        OrthoSpec("ortho_sprint_18m_default_rot", 18.0, 0.28, instantRotation = false, useEnshuuBallistics = false),
        OrthoSpec("ortho_sprint_25m_default_rot", 25.0, 0.28, instantRotation = false, useEnshuuBallistics = false),
        // Orthogonal walk with default ModuleAutoBow
        OrthoSpec("ortho_walk_18m_default_rot", 18.0, 0.215, instantRotation = false, useEnshuuBallistics = false),
        // Orthogonal sprint with INSTANT rotations (isolates 1-tick serverRotation release lag + client lerp lag)
        OrthoSpec("ortho_sprint_12m_instant_rot", 12.0, 0.28, instantRotation = true, useEnshuuBallistics = false),
        OrthoSpec("ortho_sprint_18m_instant_rot", 18.0, 0.28, instantRotation = true, useEnshuuBallistics = false),
        OrthoSpec("ortho_sprint_25m_instant_rot", 25.0, 0.28, instantRotation = true, useEnshuuBallistics = false),
        // EnshuuBallistics.solveAndVerify with a PERFECT synthetic Enshuu PredictionResult
        // + real RotationManager + AutoBowAutoShootFeature release timing!
        OrthoSpec("ortho_enshuu_perfect_pred_18m", 18.0, 0.28, instantRotation = false, useEnshuuBallistics = true),
        OrthoSpec("ortho_enshuu_perfect_pred_25m", 25.0, 0.28, instantRotation = false, useEnshuuBallistics = true),
    )

    for (spec in specs) {
        positionPlayer(anchor, yaw = 0.0f, pitch = 0.0f)
        // Start target at x = -8 so it sprints orthogonally across our view (-X -> +X)
        val startPos = shooterFeet.add(if (spec.speedX == 0.0) 0.0 else -8.0, 0.0, spec.distanceZ)
        val targetId = spawnStandingHusk(startPos)

        try {
            configureOrthogonalShot(spec)
            val capture = captureOrthogonalShot(spec, targetId, startPos)
            results += orthogonalShotResult(spec, capture)

            client { ModuleAutoBow.enabled = false }
            ticks(3)
        } finally {
            removeEntity(targetId)
        }
    }

    return results
}

private fun GameTestScope.configureOrthogonalShot(spec: OrthoSpec) {
    client {
        ModuleAutoBow.enabled = true
        AutoBowAimbotFeature.enabled = true
        AutoBowAutoShootFeature.enabled = true
        AutoBowEnshuuFeature.enabled = false
        AutoBowAimbotFeature.setChildValue("ThroughWalls", "true")
        AutoBowAimbotFeature.targetTracker.setMultiEnumValue("Priority", listOf("Type", "Distance"))
        AutoBowAutoShootFeature.setChildValue("Charged", "20")
        AutoBowAutoShootFeature.setChildValue("AimThreshold", "1.5")
        AutoBowAutoShootFeature.setChildValue("RequiresHypotheticalHit", "false")
        val rotationsGroup = AutoBowAimbotFeature.inner.filterIsInstance<RotationsValueGroup>().first()
        if (spec.instantRotation) {
            rotationsGroup.setChildValue("AngleSmooth", "Linear")
            rotationsGroup.setNestedByNameContains("TurnSpeed", "180..180")
        }
    }
}

private fun GameTestScope.captureOrthogonalShot(
    spec: OrthoSpec,
    targetId: Int,
    startPos: Vec3,
): OrthogonalShotCapture? {
    var currentServerPos = startPos
    var capture: OrthogonalShotCapture? = null

    // Hold bow draw while moving the target orthogonally on the server every single tick
    val server = client { checkNotNull(it.singleplayerServer) }
    input.holdKey { it.keyUse }
    try {
        for (tick in 1..45) {
            // Queue exact 1-tick server movement to run on the upcoming tick (no extra ticks(1)!)
            if (spec.speedX != 0.0) {
                currentServerPos = currentServerPos.add(spec.speedX, 0.0, 0.0)
                submitTargetMove(server, targetId, currentServerPos, Vec3(spec.speedX, 0.0, 0.0))
            }

            // For Enshuu perfect-prediction test, mirror AutoBowEnshuuFeature.solveAimForTarget
            // using uninterpolatedTargetPosition + 1.0 tick bow release lead.
            if (spec.useEnshuuBallistics) {
                aimWithPerfectEnshuuPrediction(targetId, spec.speedX, tick)
            }

            val preTickState = client { mc ->
                val p = checkNotNull(mc.player)
                val clientEntity = mc.level?.getEntity(targetId)
                Triple(
                    p.isUsingItem to p.ticksUsingItem,
                    RotationManager.serverRotation to RotationManager.activeRotationTarget?.rotation,
                    clientEntity?.position(),
                )
            }

            ticks(1)

            val postUsing = client { checkNotNull(it.player).isUsingItem }
            val (wasUsing, prevCharge) = preTickState.first
            val (serverRot, targetRot) = preTickState.second
            val clientTargetPos = preTickState.third

            // Detect exact tick when AutoBowAutoShootFeature released the bow!
            if (wasUsing && !postUsing && prevCharge >= 15) {
                capture = OrthogonalShotCapture(
                    serverRotation = serverRot,
                    targetRotation = targetRot ?: serverRot,
                    chargeTicks = prevCharge,
                    serverPos = currentServerPos,
                    clientLagX = if (clientTargetPos != null) {
                        clientTargetPos.x - currentServerPos.x
                    } else {
                        0.0
                    },
                )
                break
            }
        }
    } finally {
        input.releaseKey { it.keyUse }
    }
    return capture
}

private fun submitTargetMove(server: MinecraftServer, targetId: Int, pos: Vec3, vel: Vec3) {
    server.submit {
        val e = server.overworld().getEntity(targetId) ?: return@submit
        e.setPos(pos.x, pos.y, pos.z)
        e.deltaMovement = vel
    }
}

private fun GameTestScope.aimWithPerfectEnshuuPrediction(targetId: Int, speedX: Double, tick: Int) {
    client { mc ->
        val p = checkNotNull(mc.player)
        val lvl = checkNotNull(mc.level)
        val clientTarget = lvl.getEntity(targetId) as? LivingEntity
        if (clientTarget != null && p.isUsingItem) {
            val anchorPos = AutoBowServerPositionTracker.uninterpolatedPosition(clientTarget)
            val perfectPred = buildPerfectLinearPrediction(targetId, anchorPos, speedX)
            val extrap = EnshuuBallistics.createExtrapolation(
                pred = perfectPred,
                mode = 0,
                currentTick = tick,
                predTick = tick,
                liveTargetPos = anchorPos,
                leadTicks = AutoBowServerPositionTracker.releaseLeadTicks(clientTarget),
            )
            val trajInfo = TrajectoryInfo.bowWithUsageDuration(p.ticksUsingItem.coerceAtLeast(1))
                ?: TrajectoryInfo.BOW_FULL_PULL
            val sol = EnshuuBallistics.solveAndVerify(
                world = lvl,
                sourcePos = p.eyePosition,
                trajectoryInfo = trajInfo,
                targetDimensions = clientTarget.dimensions,
                extrapolation = extrap,
                allowThroughWallsPreAim = true,
            )
            if (sol != null) {
                val rotationsGroup = AutoBowAimbotFeature.inner
                    .filterIsInstance<RotationsValueGroup>()
                    .first()
                RotationManager.setRotationTarget(
                    sol.rotation,
                    priority = Priority.IMPORTANT_FOR_USAGE_2,
                    provider = ModuleAutoBow,
                    valueGroup = rotationsGroup,
                )
            }
        }
    }
}

private fun GameTestScope.orthogonalShotResult(
    spec: OrthoSpec,
    capture: OrthogonalShotCapture?,
): OrthogonalShotResult {
    return if (capture == null) {
        OrthogonalShotResult(
            name = spec.name,
            distanceZ = spec.distanceZ,
            speedX = spec.speedX,
            hit = false,
            signedLateralError = Double.NaN,
            clientPosLagX = Double.NaN,
            rotationLagDeg = Double.NaN,
            chargeTicks = 0,
        )
    } else {
        val rotLagDeg = capture.serverRotation.directionAngleTo(capture.targetRotation).toDouble()
        val trajInfo = TrajectoryInfo.bowWithUsageDuration(capture.chargeTicks) ?: TrajectoryInfo.BOW_FULL_PULL
        val trueFutureExtrap = PositionExtrapolation { t ->
            capture.serverPos.add(spec.speedX * t, 0.0, 0.0)
        }
        val (hit, signedLatErr) = verifyOrthogonalArrowOnServer(
            rotation = capture.serverRotation,
            trajectoryInfo = trajInfo,
            trueTargetExtrapolation = trueFutureExtrap,
            targetDims = EntityTypes.HUSK.dimensions,
        )
        OrthogonalShotResult(
            name = spec.name,
            distanceZ = spec.distanceZ,
            speedX = spec.speedX,
            hit = hit,
            signedLateralError = signedLatErr,
            clientPosLagX = capture.clientLagX,
            rotationLagDeg = rotLagDeg,
            chargeTicks = capture.chargeTicks,
        )
    }
}

private fun buildPerfectLinearPrediction(
    targetId: Int,
    anchorPos: Vec3,
    speedXPerTick: Double,
): EnshuuInferenceClient.PredictionResult {
    val numModes = EnshuuInferenceClient.NUM_MODES
    val numWp = EnshuuInferenceClient.NUM_WAYPOINTS
    val trajs = FloatArray(numModes * numWp * 3)
    val sigmas = FloatArray(numModes * numWp * 3) { 0.1f }
    val rhos = FloatArray(numModes * numWp)
    val modeProbs = FloatArray(numModes) { if (it == 0) 1.0f else 0.0f }
    val behaviorProbs = FloatArray(EnshuuInferenceClient.NUM_BEHAVIORS)

    for (w in 0 until numWp) {
        val dtTicks = EnshuuInferenceClient.FUTURE_DT_SEC[w] * 20.0
        trajs[w * 3] = (speedXPerTick * dtTicks).toFloat()
        trajs[w * 3 + 1] = 0.0f
        trajs[w * 3 + 2] = 0.0f
    }

    return EnshuuInferenceClient.PredictionResult(
        targetId,
        true,
        0,
        20,
        0.0f,
        anchorPos.x,
        anchorPos.y,
        anchorPos.z,
        trajs,
        sigmas,
        rhos,
        modeProbs,
        behaviorProbs,
    )
}

private fun GameTestScope.verifyOrthogonalArrowOnServer(
    rotation: Rotation,
    trajectoryInfo: TrajectoryInfo,
    trueTargetExtrapolation: PositionExtrapolation,
    targetDims: EntityDimensions,
): Pair<Boolean, Double> {
    var outcome: Pair<Boolean, Double>? = null
    onServer { level ->
        val serverPlayer = level.players().first()
        serverPlayer.deltaMovement = Vec3.ZERO
        serverPlayer.setOnGround(true)

        val arrow = Arrow(level, serverPlayer, ItemStack(Items.ARROW), ItemStack(Items.BOW))
        arrow.shootFromRotation(
            serverPlayer,
            rotation.pitch,
            rotation.yaw,
            0.0f,
            trajectoryInfo.initialVelocity.toFloat(),
            0.0f,
        )

        var hit = false
        var bestZDiff = Double.POSITIVE_INFINITY
        var signedLatErrAtTargetZ = Double.NaN

        for (tick in 1..EMP_MAX_FLIGHT_TICKS) {
            val prevPos = arrow.position()
            arrow.tick()
            val nextPos = arrow.position()

            val targetFeet = trueTargetExtrapolation.getPositionInTicks(tick.toDouble())
            val margin = max(
                ProjectileUtil.computeMargin(arrow).toDouble(),
                ((tick - 2) / 20.0).coerceIn(0.0, 0.3),
            )
            val targetBox = targetDims.makeBoundingBox(targetFeet).inflate(margin)

            if (targetBox.clip(prevPos, nextPos).isPresent) {
                hit = true
                signedLatErrAtTargetZ = ((prevPos.x + nextPos.x) * 0.5) - targetFeet.x
                break
            }

            // Track signed lateral error when the arrow crosses target Z plane
            val midZ = (prevPos.z + nextPos.z) * 0.5
            val zDiff = abs(midZ - targetFeet.z)
            if (zDiff < bestZDiff) {
                bestZDiff = zDiff
                val frac = zPlaneFraction(prevPos, nextPos, targetFeet.z)
                val arrowXAtZ = prevPos.x + (nextPos.x - prevPos.x) * frac
                val targetAtFrac = trueTargetExtrapolation.getPositionInTicks((tick - 1) + frac)
                signedLatErrAtTargetZ = arrowXAtZ - targetAtFrac.x
            }

            if (arrow.isRemoved || arrow.isInGround) {
                break
            }
        }

        outcome = hit to signedLatErrAtTargetZ
    }
    return checkNotNull(outcome)
}

private fun zPlaneFraction(prevPos: Vec3, nextPos: Vec3, targetZ: Double): Double {
    val denom = nextPos.z - prevPos.z
    return if (abs(denom) > 1e-6) ((targetZ - prevPos.z) / denom).coerceIn(0.0, 1.0) else 0.5
}
