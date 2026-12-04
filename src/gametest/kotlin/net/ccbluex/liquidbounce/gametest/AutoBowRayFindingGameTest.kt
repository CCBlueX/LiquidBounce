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
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.aiming.projectiles.SituationalProjectileAngleCalculator
import net.ccbluex.liquidbounce.utils.render.trajectory.TrajectoryInfo
import net.minecraft.core.BlockPos
import net.minecraft.world.entity.projectile.ProjectileUtil
import net.minecraft.world.entity.projectile.arrow.Arrow
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.sqrt

private const val PLATFORM_OFFSET_Y = 20
internal const val MAX_FLIGHT_TICKS = 180
internal const val SYNC_TIMEOUT_TICKS = 40

private data class FlightVerification(
    val hit: Boolean,
    val hitWall: Boolean,
    val ticks: Int,
    val minMissDistance: Double,
    val endPos: Vec3,
)

/**
 * Evaluates [SituationalProjectileAngleCalculator] (and [SituationalProjectileAngleCalculator.VerifyHitResult])
 * using real server-side Minecraft [Arrow] physics with zero bow inaccuracy and exact [PositionExtrapolation].
 *
 * Runs in benchmark mode: logs a detailed percentage breakdown across all scenario categories without failing
 * on algorithm misses, so improvements to the ray-finding / ballistic solver can be measured directly.
 */
class AutoBowRayFindingGameTest : SingleplayerGameTest({
    run("time set noon")
    run("difficulty easy")
    run("gamemode creative $playerName")
    awaitClient("creative mode") { it.player?.hasInfiniteMaterials() == true }

    val shooterAnchor = BlockPos(origin.x, origin.y + PLATFORM_OFFSET_Y, origin.z)
    val groundY = origin.y

    buildShooterPlatform(shooterAnchor)
    positionShooter(shooterAnchor)

    val scenarios = buildScenarioMatrix()
    val results = ArrayList<ScenarioResult>(scenarios.size)

    for (scenario in scenarios) {
        results += evaluateScenario(scenario, shooterAnchor, groundY)
    }

    clearShooterPlatform(shooterAnchor)
    logEvaluationReport(results)

    check(results.size == scenarios.size) {
        "Expected ${scenarios.size} evaluated scenarios, got ${results.size}"
    }
    assertNoRegressions(results)
})

private val MIN_HITS_BY_CATEGORY: Map<ScenarioCategory, Int> = mapOf(
    ScenarioCategory.STATIONARY to 22,
    ScenarioCategory.MOVING to 15,
    ScenarioCategory.MOVING_HARD to 9,
    ScenarioCategory.MOVING_SHOOTER to 0,
    ScenarioCategory.CHARGE_LEVELS to 11,
    ScenarioCategory.OBSTACLES_SOLVABLE to 14,
    ScenarioCategory.OBSTACLES_HARD to 10,
    ScenarioCategory.EXTREME to 5,
)

private fun assertNoRegressions(results: List<ScenarioResult>) {
    val regressions = mutableListOf<String>()

    for ((category, minHits) in MIN_HITS_BY_CATEGORY) {
        val catResults = results.filter { it.scenario.category == category }
        val stdHits = catResults.count { it.standardOutcome == ShotOutcome.HIT }
        val verHits = catResults.count { it.verifiedOutcome == ShotOutcome.HIT }
        if (stdHits < minHits) {
            regressions += "${category.label} (Standard): $stdHits/${catResults.size} < min $minHits"
        }
        if (verHits < minHits) {
            regressions += "${category.label} (VerifyHitResult): $verHits/${catResults.size} < min $minHits"
        }
    }

    val blockedResults = results.filter { !it.scenario.category.solvable }
    val blockedTn = blockedResults.count { it.verifiedOutcome == ShotOutcome.TRUE_NEGATIVE }
    if (blockedTn < blockedResults.size) {
        regressions += "Obstacles (Blocked) rejection: $blockedTn/${blockedResults.size} < ${blockedResults.size}"
    }

    check(regressions.isEmpty()) {
        "AutoBow ray-finding regression detected:\n" + regressions.joinToString("\n")
    }
}

private fun GameTestScope.evaluateScenario(
    scenario: RayFindingScenario,
    shooterAnchor: BlockPos,
    groundY: Int,
): ScenarioResult {
    val shooterFeet = Vec3(shooterAnchor.x + 0.5, shooterAnchor.y.toDouble(), shooterAnchor.z + 0.5)
    val baseTargetPos = shooterFeet.add(scenario.targetOffset)
    val extrapolation = scenario.extrapolationFactory(baseTargetPos)
    val trajectoryInfo = checkNotNull(TrajectoryInfo.bowWithUsageDuration(scenario.chargeTicks)) {
        "Invalid bow chargeTicks=${scenario.chargeTicks} for ${scenario.name}"
    }

    val placedBlocks = placeScenarioObstacles(shooterAnchor, scenario)

    try {
        val (stdRotation, verifiedRotation) = calculateRotations(scenario, trajectoryInfo, extrapolation)

        val (stdOutcome, stdMiss) = classifyRotation(
            scenario = scenario,
            rotation = stdRotation,
            trajectoryInfo = trajectoryInfo,
            extrapolation = extrapolation,
            placedBlocks = placedBlocks,
            groundY = groundY,
            isBlockedMode = false,
        )
        val (verOutcome, verMiss) = classifyRotation(
            scenario = scenario,
            rotation = verifiedRotation,
            trajectoryInfo = trajectoryInfo,
            extrapolation = extrapolation,
            placedBlocks = placedBlocks,
            groundY = groundY,
            isBlockedMode = !scenario.category.solvable,
        )

        return ScenarioResult(
            scenario = scenario,
            standardOutcome = stdOutcome,
            standardMissDist = stdMiss,
            verifiedOutcome = verOutcome,
            verifiedMissDist = verMiss,
        )
    } finally {
        clearScenarioObstacles(placedBlocks)
    }
}

private fun GameTestScope.calculateRotations(
    scenario: RayFindingScenario,
    trajectoryInfo: TrajectoryInfo,
    extrapolation: PositionExtrapolation,
): Pair<Rotation?, Rotation?> {
    return client { mc ->
        val p = checkNotNull(mc.player)
        val prevVel = p.deltaMovement
        val prevOnGround = p.onGround()
        try {
            p.deltaMovement = scenario.shooterVelocity
            p.setOnGround(scenario.shooterOnGround)
            val sourcePos = p.eyePosition
            val std = SituationalProjectileAngleCalculator.calculateAngleFor(
                projectileInfo = trajectoryInfo,
                sourcePos = sourcePos,
                targetPosFunction = extrapolation,
                targetShape = scenario.targetDimensions,
            )
            val verified = SituationalProjectileAngleCalculator.VerifyHitResult.calculateAngleFor(
                projectileInfo = trajectoryInfo,
                sourcePos = sourcePos,
                targetPosFunction = extrapolation,
                targetShape = scenario.targetDimensions,
            )
            std to verified
        } finally {
            p.deltaMovement = prevVel
            p.setOnGround(prevOnGround)
        }
    }
}

private fun GameTestScope.classifyRotation(
    scenario: RayFindingScenario,
    rotation: Rotation?,
    trajectoryInfo: TrajectoryInfo,
    extrapolation: PositionExtrapolation,
    placedBlocks: Set<BlockPos>,
    groundY: Int,
    isBlockedMode: Boolean,
): Pair<ShotOutcome, Double?> {
    if (isBlockedMode) {
        return if (rotation == null) {
            ShotOutcome.TRUE_NEGATIVE to null
        } else {
            val verification =
                verifyArrowOnServer(scenario, rotation, trajectoryInfo, extrapolation, placedBlocks, groundY)
            if (verification.hit) {
                ShotOutcome.HIT to 0.0
            } else {
                ShotOutcome.FALSE_POSITIVE to verification.minMissDistance
            }
        }
    }

    if (rotation == null) {
        return ShotOutcome.NO_SOLUTION to null
    }

    val verification = verifyArrowOnServer(scenario, rotation, trajectoryInfo, extrapolation, placedBlocks, groundY)
    return when {
        verification.hit -> ShotOutcome.HIT to 0.0
        verification.hitWall -> ShotOutcome.WALL_HIT to verification.minMissDistance
        else -> ShotOutcome.MISS to verification.minMissDistance
    }
}

private fun GameTestScope.verifyArrowOnServer(
    scenario: RayFindingScenario,
    rotation: Rotation,
    trajectoryInfo: TrajectoryInfo,
    extrapolation: PositionExtrapolation,
    placedBlocks: Set<BlockPos>,
    groundY: Int,
): FlightVerification {
    var result: FlightVerification? = null
    onIntegratedServer { level ->
        val serverPlayer = level.players().first()
        val prevVel = serverPlayer.deltaMovement
        val prevOnGround = serverPlayer.onGround()
        try {
            serverPlayer.deltaMovement = scenario.shooterVelocity
            serverPlayer.setOnGround(scenario.shooterOnGround)

            val arrow = Arrow(level, serverPlayer, ItemStack(Items.ARROW), ItemStack(Items.BOW))
            arrow.shootFromRotation(
                serverPlayer,
                rotation.pitch,
                rotation.yaw,
                0.0f,
                trajectoryInfo.initialVelocity.toFloat(),
                0.0f,
            )
            // ServerPlayer.getKnownMovement() reads lastKnownClientMovement (not deltaMovement),
            // so mirror vanilla Projectile.shootFromRotation's shooter velocity inheritance explicitly.
            if (scenario.shooterVelocity != Vec3.ZERO) {
                arrow.deltaMovement = arrow.deltaMovement.add(
                    scenario.shooterVelocity.x,
                    if (scenario.shooterOnGround) 0.0 else scenario.shooterVelocity.y,
                    scenario.shooterVelocity.z,
                )
            }

            result = simulateArrowFlight(arrow, scenario, extrapolation, placedBlocks, groundY)
        } finally {
            serverPlayer.deltaMovement = prevVel
            serverPlayer.setOnGround(prevOnGround)
        }
    }
    return checkNotNull(result)
}

private fun simulateArrowFlight(
    arrow: Arrow,
    scenario: RayFindingScenario,
    extrapolation: PositionExtrapolation,
    placedBlocks: Set<BlockPos>,
    groundY: Int,
): FlightVerification {
    var minMissDist = Double.POSITIVE_INFINITY
    var hit = false
    var hitWall = false
    var finalTick = MAX_FLIGHT_TICKS

    for (tick in 1..MAX_FLIGHT_TICKS) {
        val prevPos = arrow.position()
        arrow.tick()
        val nextPos = arrow.position()

        val targetFeet = extrapolation.getPositionInTicks(tick.toDouble())
        val margin = max(
            ProjectileUtil.computeMargin(arrow).toDouble(),
            ((tick - 2) / 20.0).coerceIn(0.0, 0.3),
        )
        val targetBox = scenario.targetDimensions.makeBoundingBox(targetFeet).inflate(margin)

        if (targetBox.clip(prevPos, nextPos).isPresent) {
            hit = true
            finalTick = tick
            minMissDist = 0.0
            break
        }

        val dist = segmentToBoxDistance(prevPos, nextPos, targetBox)
        if (dist < minMissDist) {
            minMissDist = dist
        }

        if (arrow.isRemoved || arrow.isInGround) {
            finalTick = tick
            hitWall = isObstacleHit(nextPos, placedBlocks, groundY)
            break
        }
    }

    return FlightVerification(
        hit = hit,
        hitWall = hitWall,
        ticks = finalTick,
        minMissDistance = minMissDist,
        endPos = arrow.position(),
    )
}

private fun isObstacleHit(pos: Vec3, placedBlocks: Set<BlockPos>, groundY: Int): Boolean {
    if (placedBlocks.isEmpty()) return false
    if (pos.y <= groundY + 0.15) return false
    val center = BlockPos(floor(pos.x).toInt(), floor(pos.y).toInt(), floor(pos.z).toInt())
    for (dx in -1..1) {
        for (dy in -1..1) {
            for (dz in -1..1) {
                if (center.offset(dx, dy, dz) in placedBlocks) {
                    return true
                }
            }
        }
    }
    return false
}

private fun segmentToBoxDistance(start: Vec3, end: Vec3, box: AABB): Double {
    val samples = 8
    var best = Double.POSITIVE_INFINITY
    for (i in 0..samples) {
        val t = i.toDouble() / samples
        val px = start.x + (end.x - start.x) * t
        val py = start.y + (end.y - start.y) * t
        val pz = start.z + (end.z - start.z) * t
        val dx = max(0.0, max(box.minX - px, px - box.maxX))
        val dy = max(0.0, max(box.minY - py, py - box.maxY))
        val dz = max(0.0, max(box.minZ - pz, pz - box.maxZ))
        val d = sqrt(dx * dx + dy * dy + dz * dz)
        if (d < best) best = d
    }
    return best
}
