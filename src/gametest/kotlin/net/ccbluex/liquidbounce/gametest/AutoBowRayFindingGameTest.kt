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
import net.ccbluex.liquidbounce.utils.client.logger
import net.ccbluex.liquidbounce.utils.render.trajectory.TrajectoryInfo
import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.entity.EntityDimensions
import net.minecraft.world.entity.EntityTypes
import net.minecraft.world.entity.projectile.ProjectileUtil
import net.minecraft.world.entity.projectile.arrow.Arrow
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.SlabBlock
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.properties.SlabType
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

private const val PLATFORM_OFFSET_Y = 20
private const val MAX_FLIGHT_TICKS = 180
private const val SYNC_TIMEOUT_TICKS = 40
private const val SERVER_SUBMIT_TIMEOUT_SEC = 10L
private const val PLAYER_WALK_SPEED = 0.215
private const val PLAYER_SPRINT_SPEED = 0.28
private const val PLAYER_SPEED2_SPRINT = 0.39
private const val MC_JUMP_VELOCITY = 0.42
private const val MC_PLAYER_GRAVITY = 0.08
private const val MC_PLAYER_DRAG_Y = 0.98

private val PLAYER_DIMENSIONS: EntityDimensions = EntityTypes.PLAYER.dimensions
private val SNEAKING_DIMENSIONS: EntityDimensions = EntityDimensions.scalable(0.6f, 1.5f)

private enum class ScenarioCategory(val label: String, val solvable: Boolean) {
    STATIONARY("Stationary (Open)", solvable = true),
    MOVING("Moving (Linear/Jump)", solvable = true),
    MOVING_HARD("Moving (Hard/Curved)", solvable = true),
    MOVING_SHOOTER("Moving Shooter", solvable = true),
    CHARGE_LEVELS("Bow Charge Levels", solvable = true),
    OBSTACLES_SOLVABLE("Obstacles (Standard)", solvable = true),
    OBSTACLES_HARD("Obstacles (Hard/Tight)", solvable = true),
    EXTREME("Extreme Range/Angle", solvable = true),
    OBSTACLES_BLOCKED("Obstacles (Blocked)", solvable = false),
}

private enum class ShotOutcome {
    HIT,
    WALL_HIT,
    MISS,
    NO_SOLUTION,
    TRUE_NEGATIVE,
    FALSE_POSITIVE,
}

private data class BlockBox(
    val minX: Int,
    val minY: Int,
    val minZ: Int,
    val maxX: Int,
    val maxY: Int,
    val maxZ: Int,
    val state: BlockState = Blocks.STONE.defaultBlockState(),
) {
    fun forEachPos(origin: BlockPos, action: (BlockPos, BlockState) -> Unit) {
        for (x in minX..maxX) {
            for (y in minY..maxY) {
                for (z in minZ..maxZ) {
                    action(origin.offset(x, y, z), state)
                }
            }
        }
    }
}

private data class RayFindingScenario(
    val name: String,
    val category: ScenarioCategory,
    val targetOffset: Vec3,
    val chargeTicks: Int = 20,
    val targetDimensions: EntityDimensions = PLAYER_DIMENSIONS,
    val shooterVelocity: Vec3 = Vec3.ZERO,
    val shooterOnGround: Boolean = true,
    val obstacles: List<BlockBox> = emptyList(),
    val cutouts: List<BlockBox> = emptyList(),
    val extrapolationFactory: (baseTargetPos: Vec3) -> PositionExtrapolation = { PositionExtrapolation.constant(it) },
)

private data class FlightVerification(
    val hit: Boolean,
    val hitWall: Boolean,
    val ticks: Int,
    val minMissDistance: Double,
    val endPos: Vec3,
)

private data class ScenarioResult(
    val scenario: RayFindingScenario,
    val standardOutcome: ShotOutcome,
    val standardMissDist: Double?,
    val verifiedOutcome: ShotOutcome,
    val verifiedMissDist: Double?,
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

private fun GameTestScope.buildShooterPlatform(anchor: BlockPos) {
    onIntegratedServer { level ->
        level.setBlock(anchor.below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL)
    }
    awaitClient("shooter platform synced", SYNC_TIMEOUT_TICKS) { mc ->
        mc.level?.getBlockState(anchor.below())?.isAir == false
    }
}

private fun GameTestScope.clearShooterPlatform(anchor: BlockPos) {
    onIntegratedServer { level ->
        level.setBlock(anchor.below(), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL)
    }
    ticks(2)
}

private fun GameTestScope.positionShooter(anchor: BlockPos) {
    val targetX = anchor.x + 0.5
    val targetY = anchor.y.toDouble()
    val targetZ = anchor.z + 0.5
    onIntegratedServer { level ->
        val serverPlayer = level.players().first()
        serverPlayer.abilities.flying = false
        serverPlayer.onUpdateAbilities()
        serverPlayer.setPos(targetX, targetY, targetZ)
        serverPlayer.deltaMovement = Vec3.ZERO
        serverPlayer.setOnGround(true)
        serverPlayer.connection.teleport(targetX, targetY, targetZ, 0.0f, 0.0f)
    }
    awaitClient("shooter positioned on platform", SYNC_TIMEOUT_TICKS) { mc ->
        val p = mc.player ?: return@awaitClient false
        p.position().distanceToSqr(Vec3(targetX, targetY, targetZ)) < 0.01 &&
            p.deltaMovement.horizontalDistanceSqr() < 1e-4
    }
    ticks(2)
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
        val (stdRotation, verifiedRotation) = client { mc ->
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
            val verification = verifyArrowOnServer(scenario, rotation, trajectoryInfo, extrapolation, placedBlocks, groundY)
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

private fun GameTestScope.placeScenarioObstacles(
    shooterAnchor: BlockPos,
    scenario: RayFindingScenario,
): Set<BlockPos> {
    if (scenario.obstacles.isEmpty()) return emptySet()

    val blockMap = LinkedHashMap<BlockPos, BlockState>()
    for (box in scenario.obstacles) {
        box.forEachPos(shooterAnchor) { pos, state -> blockMap[pos] = state }
    }
    for (cutout in scenario.cutouts) {
        cutout.forEachPos(shooterAnchor) { pos, _ -> blockMap.remove(pos) }
    }
    if (blockMap.isEmpty()) return emptySet()

    onIntegratedServer { level ->
        for ((pos, state) in blockMap) {
            level.setBlock(pos, state, Block.UPDATE_ALL)
        }
    }

    val keys = blockMap.keys
    val firstCheck = keys.first()
    val lastCheck = keys.last()
    awaitClient("obstacles synced for ${scenario.name}", SYNC_TIMEOUT_TICKS) { mc ->
        val lvl = mc.level ?: return@awaitClient false
        !lvl.getBlockState(firstCheck).isAir && !lvl.getBlockState(lastCheck).isAir
    }
    ticks(1)
    return keys.toSet()
}

private fun GameTestScope.clearScenarioObstacles(placedBlocks: Set<BlockPos>) {
    if (placedBlocks.isEmpty()) return
    onIntegratedServer { level ->
        for (pos in placedBlocks) {
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL)
        }
    }
    val sampleCheck = placedBlocks.first()
    val lastCheck = placedBlocks.last()
    awaitClient("obstacles cleared", SYNC_TIMEOUT_TICKS) { mc ->
        val lvl = mc.level ?: return@awaitClient false
        lvl.getBlockState(sampleCheck).isAir && lvl.getBlockState(lastCheck).isAir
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

            result = FlightVerification(
                hit = hit,
                hitWall = hitWall,
                ticks = finalTick,
                minMissDistance = minMissDist,
                endPos = arrow.position(),
            )
        } finally {
            serverPlayer.deltaMovement = prevVel
            serverPlayer.setOnGround(prevOnGround)
        }
    }
    return checkNotNull(result)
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

private fun GameTestScope.onIntegratedServer(action: (ServerLevel) -> Unit) {
    val server = client { mc ->
        checkNotNull(mc.singleplayerServer) { "Integrated server is not running" }
    }
    val future = server.submit {
        val level = server.overworld()
        action(level)
    }
    var waited = 0
    while (!future.isDone && waited < SYNC_TIMEOUT_TICKS) {
        ticks(1)
        waited++
    }
    check(future.isDone) { "Integrated server task did not complete within $SYNC_TIMEOUT_TICKS ticks" }
    future.get(SERVER_SUBMIT_TIMEOUT_SEC, TimeUnit.SECONDS)
}

private fun linearExtrapolation(basePos: Vec3, velocityPerTick: Vec3): PositionExtrapolation {
    return PositionExtrapolation { ticks ->
        basePos.add(
            velocityPerTick.x * ticks,
            velocityPerTick.y * ticks,
            velocityPerTick.z * ticks,
        )
    }
}

/**
 * Exact discrete Minecraft jump parabola (initial vy = 0.42, gravity = 0.08, drag = 0.98)
 * with constant horizontal velocity and landing on [basePos.y].
 */
private fun jumpExtrapolation(basePos: Vec3, horizVelocity: Vec3): PositionExtrapolation {
    val maxTicks = MAX_FLIGHT_TICKS
    val positions = ArrayList<Vec3>(maxTicks + 1)
    var x = basePos.x
    var y = basePos.y
    var z = basePos.z
    var vy = MC_JUMP_VELOCITY
    positions += Vec3(x, y, z)
    for (t in 1..maxTicks) {
        x += horizVelocity.x
        z += horizVelocity.z
        y += vy
        if (y <= basePos.y) {
            y = basePos.y
            vy = MC_JUMP_VELOCITY
        } else {
            vy = (vy - MC_PLAYER_GRAVITY) * MC_PLAYER_DRAG_Y
        }
        positions += Vec3(x, y, z)
    }
    return sampledExtrapolation(positions)
}

/**
 * Exact discrete Minecraft free-fall trajectory (gravity = 0.08, drag = 0.98)
 * with constant horizontal velocity, stopping at [floorY].
 */
private fun fallExtrapolation(basePos: Vec3, horizVelocity: Vec3, floorY: Double): PositionExtrapolation {
    val maxTicks = MAX_FLIGHT_TICKS
    val positions = ArrayList<Vec3>(maxTicks + 1)
    var x = basePos.x
    var y = basePos.y
    var z = basePos.z
    var vy = 0.0
    positions += Vec3(x, y, z)
    for (t in 1..maxTicks) {
        x += horizVelocity.x
        z += horizVelocity.z
        if (y > floorY) {
            vy = (vy - MC_PLAYER_GRAVITY) * MC_PLAYER_DRAG_Y
            y = max(floorY, y + vy)
        }
        positions += Vec3(x, y, z)
    }
    return sampledExtrapolation(positions)
}

/**
 * Curved circular strafe path around a center point (tests non-linear curved extrapolation).
 */
private fun circleStrafeExtrapolation(basePos: Vec3, radius: Double, angularSpeedRadPerTick: Double): PositionExtrapolation {
    val center = Vec3(basePos.x, basePos.y, basePos.z + radius)
    return PositionExtrapolation { ticks ->
        val angle = angularSpeedRadPerTick * ticks
        Vec3(
            center.x + sin(angle) * radius,
            center.y,
            center.z - cos(angle) * radius,
        )
    }
}

/**
 * Sharp zig-zag strafe reversing direction every [periodTicks] ticks.
 */
private fun zigZagExtrapolation(basePos: Vec3, speed: Double, periodTicks: Int): PositionExtrapolation {
    val positions = ArrayList<Vec3>(MAX_FLIGHT_TICKS + 1)
    var x = basePos.x
    positions += basePos
    for (t in 1..MAX_FLIGHT_TICKS) {
        val dir = if (((t - 1) / periodTicks) % 2 == 0) 1.0 else -1.0
        x += speed * dir
        positions += Vec3(x, basePos.y, basePos.z)
    }
    return sampledExtrapolation(positions)
}

private fun sampledExtrapolation(samples: List<Vec3>): PositionExtrapolation {
    return PositionExtrapolation { ticks ->
        if (ticks <= 0.0) return@PositionExtrapolation samples.first()
        val lastIdx = samples.lastIndex
        if (ticks >= lastIdx) return@PositionExtrapolation samples[lastIdx]
        val lo = floor(ticks).toInt()
        val hi = (lo + 1).coerceAtMost(lastIdx)
        val frac = ticks - lo
        val a = samples[lo]
        val b = samples[hi]
        Vec3(
            a.x + (b.x - a.x) * frac,
            a.y + (b.y - a.y) * frac,
            a.z + (b.z - a.z) * frac,
        )
    }
}

private fun bottomSlab(): BlockState = Blocks.STONE_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.BOTTOM)
private fun topSlab(): BlockState = Blocks.STONE_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.TOP)

private fun buildScenarioMatrix(): List<RayFindingScenario> = buildList {
    // =========================================================================
    // 1. STATIONARY (Open sightline, full pull)
    // =========================================================================
    for (dist in listOf(2.5, 3.5, 4.5, 4.9, 5.5, 10.0, 15.0, 20.0, 30.0, 45.0, 60.0, 75.0)) {
        add(RayFindingScenario("stationary_flat_${dist}m", ScenarioCategory.STATIONARY, Vec3(0.0, 0.0, dist)))
    }
    add(RayFindingScenario("stationary_up_4m_y+3", ScenarioCategory.STATIONARY, Vec3(0.0, 3.0, 4.0)))
    add(RayFindingScenario("stationary_up_10m_y+4", ScenarioCategory.STATIONARY, Vec3(0.0, 4.0, 10.0)))
    add(RayFindingScenario("stationary_up_15m_y+8", ScenarioCategory.STATIONARY, Vec3(0.0, 8.0, 15.0)))
    add(RayFindingScenario("stationary_up_25m_y+12", ScenarioCategory.STATIONARY, Vec3(0.0, 12.0, 25.0)))
    add(RayFindingScenario("stationary_down_4m_y-3", ScenarioCategory.STATIONARY, Vec3(0.0, -3.0, 4.0)))
    add(RayFindingScenario("stationary_down_10m_y-4", ScenarioCategory.STATIONARY, Vec3(0.0, -4.0, 10.0)))
    add(RayFindingScenario("stationary_down_15m_y-8", ScenarioCategory.STATIONARY, Vec3(0.0, -8.0, 15.0)))
    add(RayFindingScenario("stationary_down_25m_y-12", ScenarioCategory.STATIONARY, Vec3(0.0, -12.0, 25.0)))
    add(RayFindingScenario("stationary_diag_12x12", ScenarioCategory.STATIONARY, Vec3(12.0, 0.0, 12.0)))
    add(RayFindingScenario("stationary_diag_20x-15_y+5", ScenarioCategory.STATIONARY, Vec3(20.0, 5.0, -15.0)))

    // =========================================================================
    // 2. MOVING (Linear / Jump / Fall, perfect extrapolation)
    // =========================================================================
    add(
        RayFindingScenario(
            name = "moving_strafe_walk_4m",
            category = ScenarioCategory.MOVING,
            targetOffset = Vec3(-1.0, 0.0, 4.0),
            extrapolationFactory = { linearExtrapolation(it, Vec3(PLAYER_WALK_SPEED, 0.0, 0.0)) },
        )
    )
    add(
        RayFindingScenario(
            name = "moving_strafe_walk_10m",
            category = ScenarioCategory.MOVING,
            targetOffset = Vec3(-2.0, 0.0, 10.0),
            extrapolationFactory = { linearExtrapolation(it, Vec3(PLAYER_WALK_SPEED, 0.0, 0.0)) },
        )
    )
    add(
        RayFindingScenario(
            name = "moving_strafe_sprint_20m",
            category = ScenarioCategory.MOVING,
            targetOffset = Vec3(-3.0, 0.0, 20.0),
            extrapolationFactory = { linearExtrapolation(it, Vec3(PLAYER_SPRINT_SPEED, 0.0, 0.0)) },
        )
    )
    add(
        RayFindingScenario(
            name = "moving_strafe_sprint_35m",
            category = ScenarioCategory.MOVING,
            targetOffset = Vec3(-5.0, 0.0, 35.0),
            extrapolationFactory = { linearExtrapolation(it, Vec3(PLAYER_SPRINT_SPEED, 0.0, 0.0)) },
        )
    )
    add(
        RayFindingScenario(
            name = "moving_strafe_speed2_20m",
            category = ScenarioCategory.MOVING,
            targetOffset = Vec3(-4.0, 0.0, 20.0),
            extrapolationFactory = { linearExtrapolation(it, Vec3(PLAYER_SPEED2_SPRINT, 0.0, 0.0)) },
        )
    )
    add(
        RayFindingScenario(
            name = "moving_toward_15m",
            category = ScenarioCategory.MOVING,
            targetOffset = Vec3(0.0, 0.0, 15.0),
            extrapolationFactory = { linearExtrapolation(it, Vec3(0.0, 0.0, -PLAYER_SPRINT_SPEED)) },
        )
    )
    add(
        RayFindingScenario(
            name = "moving_toward_30m",
            category = ScenarioCategory.MOVING,
            targetOffset = Vec3(0.0, 0.0, 30.0),
            extrapolationFactory = { linearExtrapolation(it, Vec3(0.0, 0.0, -PLAYER_SPRINT_SPEED)) },
        )
    )
    add(
        RayFindingScenario(
            name = "moving_away_10m",
            category = ScenarioCategory.MOVING,
            targetOffset = Vec3(0.0, 0.0, 10.0),
            extrapolationFactory = { linearExtrapolation(it, Vec3(0.0, 0.0, PLAYER_SPRINT_SPEED)) },
        )
    )
    add(
        RayFindingScenario(
            name = "moving_away_25m",
            category = ScenarioCategory.MOVING,
            targetOffset = Vec3(0.0, 0.0, 25.0),
            extrapolationFactory = { linearExtrapolation(it, Vec3(0.0, 0.0, PLAYER_SPRINT_SPEED)) },
        )
    )
    add(
        RayFindingScenario(
            name = "moving_diagonal_15m",
            category = ScenarioCategory.MOVING,
            targetOffset = Vec3(-2.0, 0.0, 15.0),
            extrapolationFactory = { linearExtrapolation(it, Vec3(0.20, 0.0, 0.20)) },
        )
    )
    add(
        RayFindingScenario(
            name = "moving_diagonal_30m",
            category = ScenarioCategory.MOVING,
            targetOffset = Vec3(-4.0, 0.0, 30.0),
            extrapolationFactory = { linearExtrapolation(it, Vec3(0.20, 0.0, -0.20)) },
        )
    )
    add(
        RayFindingScenario(
            name = "moving_sprint_jump_12m",
            category = ScenarioCategory.MOVING,
            targetOffset = Vec3(-2.0, 0.0, 12.0),
            extrapolationFactory = { jumpExtrapolation(it, Vec3(PLAYER_SPRINT_SPEED, 0.0, 0.0)) },
        )
    )
    add(
        RayFindingScenario(
            name = "moving_sprint_jump_25m",
            category = ScenarioCategory.MOVING,
            targetOffset = Vec3(-4.0, 0.0, 25.0),
            extrapolationFactory = { jumpExtrapolation(it, Vec3(PLAYER_SPRINT_SPEED, 0.0, 0.0)) },
        )
    )
    add(
        RayFindingScenario(
            name = "moving_fall_15m",
            category = ScenarioCategory.MOVING,
            targetOffset = Vec3(0.0, 8.0, 15.0),
            extrapolationFactory = { fallExtrapolation(it, Vec3(PLAYER_WALK_SPEED, 0.0, 0.0), it.y - 20.0) },
        )
    )
    add(
        RayFindingScenario(
            name = "moving_fall_25m",
            category = ScenarioCategory.MOVING,
            targetOffset = Vec3(0.0, 10.0, 25.0),
            extrapolationFactory = { fallExtrapolation(it, Vec3(0.0, 0.0, -PLAYER_WALK_SPEED), it.y - 22.0) },
        )
    )

    // =========================================================================
    // 3. MOVING_HARD (Non-linear paths, high-elevation sprint, moving past cover)
    // =========================================================================
    // Target starts behind a wall at t=0, emerges into the open by impact time!
    add(
        RayFindingScenario(
            name = "moving_emerge_from_cover_18m",
            category = ScenarioCategory.MOVING_HARD,
            targetOffset = Vec3(-1.5, 0.0, 18.0),
            obstacles = listOf(BlockBox(-5, 0, 16, -1, 3, 16)),
            extrapolationFactory = { linearExtrapolation(it, Vec3(PLAYER_SPRINT_SPEED, 0.0, 0.0)) },
        )
    )
    // Target crosses a 2-block gap between two walls at 22m
    add(
        RayFindingScenario(
            name = "moving_cross_wall_gap_22m",
            category = ScenarioCategory.MOVING_HARD,
            targetOffset = Vec3(-2.5, 0.0, 22.0),
            obstacles = listOf(
                BlockBox(-6, 0, 20, -2, 3, 20),
                BlockBox(2, 0, 20, 6, 3, 20),
            ),
            extrapolationFactory = { linearExtrapolation(it, Vec3(PLAYER_SPRINT_SPEED, 0.0, 0.0)) },
        )
    )
    // Target sprints behind 1-block half-cover (upper body exposed while moving!)
    add(
        RayFindingScenario(
            name = "moving_behind_half_cover_20m",
            category = ScenarioCategory.MOVING_HARD,
            targetOffset = Vec3(-3.0, 0.0, 20.0),
            obstacles = listOf(BlockBox(-5, 0, 18, 5, 0, 18)),
            extrapolationFactory = { linearExtrapolation(it, Vec3(PLAYER_SPRINT_SPEED, 0.0, 0.0)) },
        )
    )
    // Circle-strafing target at 20m & 35m
    add(
        RayFindingScenario(
            name = "moving_circle_strafe_20m",
            category = ScenarioCategory.MOVING_HARD,
            targetOffset = Vec3(0.0, 0.0, 20.0),
            extrapolationFactory = { circleStrafeExtrapolation(it, radius = 4.0, angularSpeedRadPerTick = 0.065) },
        )
    )
    add(
        RayFindingScenario(
            name = "moving_circle_strafe_35m",
            category = ScenarioCategory.MOVING_HARD,
            targetOffset = Vec3(0.0, 0.0, 35.0),
            extrapolationFactory = { circleStrafeExtrapolation(it, radius = 5.0, angularSpeedRadPerTick = 0.055) },
        )
    )
    // Zig-zagging target reversing every 8 ticks
    add(
        RayFindingScenario(
            name = "moving_zigzag_18m",
            category = ScenarioCategory.MOVING_HARD,
            targetOffset = Vec3(0.0, 0.0, 18.0),
            extrapolationFactory = { zigZagExtrapolation(it, speed = PLAYER_SPRINT_SPEED, periodTicks = 8) },
        )
    )
    add(
        RayFindingScenario(
            name = "moving_zigzag_32m",
            category = ScenarioCategory.MOVING_HARD,
            targetOffset = Vec3(0.0, 0.0, 32.0),
            extrapolationFactory = { zigZagExtrapolation(it, speed = PLAYER_SPRINT_SPEED, periodTicks = 10) },
        )
    )
    // High-elevation diagonal sprint-jump (bridge 10 blocks up, 30m away)
    add(
        RayFindingScenario(
            name = "moving_bridge_jump_30m_y+10",
            category = ScenarioCategory.MOVING_HARD,
            targetOffset = Vec3(-4.0, 10.0, 30.0),
            extrapolationFactory = { jumpExtrapolation(it, Vec3(0.22, 0.0, 0.16)) },
        )
    )
    // Fast long-range sprint at 55m
    add(
        RayFindingScenario(
            name = "moving_sprint_long_55m",
            category = ScenarioCategory.MOVING_HARD,
            targetOffset = Vec3(-6.0, 0.0, 55.0),
            extrapolationFactory = { linearExtrapolation(it, Vec3(PLAYER_SPRINT_SPEED, 0.0, 0.0)) },
        )
    )
    // Sneaking player (smaller 0.6 x 1.5 hitbox) strafing at 25m
    add(
        RayFindingScenario(
            name = "moving_sneak_strafe_25m",
            category = ScenarioCategory.MOVING_HARD,
            targetOffset = Vec3(-2.0, 0.0, 25.0),
            targetDimensions = SNEAKING_DIMENSIONS,
            extrapolationFactory = { linearExtrapolation(it, Vec3(0.065, 0.0, 0.0)) },
        )
    )

    // =========================================================================
    // 4. MOVING SHOOTER (Arrow inherits shooter velocity!)
    // =========================================================================
    add(
        RayFindingScenario(
            name = "shooter_strafe_walk_15m",
            category = ScenarioCategory.MOVING_SHOOTER,
            targetOffset = Vec3(0.0, 0.0, 15.0),
            shooterVelocity = Vec3(PLAYER_WALK_SPEED, 0.0, 0.0),
            shooterOnGround = true,
        )
    )
    add(
        RayFindingScenario(
            name = "shooter_strafe_sprint_25m",
            category = ScenarioCategory.MOVING_SHOOTER,
            targetOffset = Vec3(0.0, 0.0, 25.0),
            shooterVelocity = Vec3(PLAYER_SPRINT_SPEED, 0.0, 0.0),
            shooterOnGround = true,
        )
    )
    add(
        RayFindingScenario(
            name = "shooter_strafe_sprint_40m",
            category = ScenarioCategory.MOVING_SHOOTER,
            targetOffset = Vec3(0.0, 0.0, 40.0),
            shooterVelocity = Vec3(-PLAYER_SPRINT_SPEED, 0.0, 0.0),
            shooterOnGround = true,
        )
    )
    add(
        RayFindingScenario(
            name = "shooter_jump_shot_20m",
            category = ScenarioCategory.MOVING_SHOOTER,
            targetOffset = Vec3(0.0, 0.0, 20.0),
            shooterVelocity = Vec3(0.0, 0.35, 0.0),
            shooterOnGround = false,
        )
    )
    add(
        RayFindingScenario(
            name = "shooter_fall_shot_20m",
            category = ScenarioCategory.MOVING_SHOOTER,
            targetOffset = Vec3(0.0, 0.0, 20.0),
            shooterVelocity = Vec3(0.0, -0.45, 0.0),
            shooterOnGround = false,
        )
    )
    add(
        RayFindingScenario(
            name = "shooter_strafe_vs_moving_25m",
            category = ScenarioCategory.MOVING_SHOOTER,
            targetOffset = Vec3(-3.0, 0.0, 25.0),
            shooterVelocity = Vec3(-PLAYER_WALK_SPEED, 0.0, 0.0),
            shooterOnGround = true,
            extrapolationFactory = { linearExtrapolation(it, Vec3(PLAYER_SPRINT_SPEED, 0.0, 0.0)) },
        )
    )
    add(
        RayFindingScenario(
            name = "shooter_air_strafe_vs_moving_18m",
            category = ScenarioCategory.MOVING_SHOOTER,
            targetOffset = Vec3(-2.0, 2.0, 18.0),
            shooterVelocity = Vec3(PLAYER_WALK_SPEED, 0.25, 0.1),
            shooterOnGround = false,
            extrapolationFactory = { linearExtrapolation(it, Vec3(PLAYER_WALK_SPEED, 0.0, 0.0)) },
        )
    )

    // =========================================================================
    // 5. BOW CHARGE LEVELS (All physically reachable!)
    // =========================================================================
    add(RayFindingScenario("charge_5t_stationary_3.5m", ScenarioCategory.CHARGE_LEVELS, Vec3(0.0, 0.0, 3.5), chargeTicks = 5))
    add(RayFindingScenario("charge_5t_stationary_5.0m", ScenarioCategory.CHARGE_LEVELS, Vec3(0.0, 0.0, 5.0), chargeTicks = 5))
    add(RayFindingScenario("charge_7t_stationary_8m", ScenarioCategory.CHARGE_LEVELS, Vec3(0.0, 0.0, 8.0), chargeTicks = 7))
    add(RayFindingScenario("charge_7t_stationary_12m", ScenarioCategory.CHARGE_LEVELS, Vec3(0.0, 0.0, 12.0), chargeTicks = 7))
    add(RayFindingScenario("charge_10t_stationary_4m", ScenarioCategory.CHARGE_LEVELS, Vec3(0.0, 0.0, 4.0), chargeTicks = 10))
    add(RayFindingScenario("charge_10t_stationary_12m", ScenarioCategory.CHARGE_LEVELS, Vec3(0.0, 0.0, 12.0), chargeTicks = 10))
    add(RayFindingScenario("charge_10t_stationary_25m", ScenarioCategory.CHARGE_LEVELS, Vec3(0.0, 0.0, 25.0), chargeTicks = 10))
    add(
        RayFindingScenario(
            name = "charge_10t_moving_15m",
            category = ScenarioCategory.CHARGE_LEVELS,
            targetOffset = Vec3(-2.0, 0.0, 15.0),
            chargeTicks = 10,
            extrapolationFactory = { linearExtrapolation(it, Vec3(PLAYER_WALK_SPEED, 0.0, 0.0)) },
        )
    )
    add(RayFindingScenario("charge_15t_stationary_15m", ScenarioCategory.CHARGE_LEVELS, Vec3(0.0, 0.0, 15.0), chargeTicks = 15))
    add(RayFindingScenario("charge_15t_stationary_30m", ScenarioCategory.CHARGE_LEVELS, Vec3(0.0, 0.0, 30.0), chargeTicks = 15))
    add(
        RayFindingScenario(
            name = "charge_15t_moving_20m",
            category = ScenarioCategory.CHARGE_LEVELS,
            targetOffset = Vec3(-3.0, 0.0, 20.0),
            chargeTicks = 15,
            extrapolationFactory = { linearExtrapolation(it, Vec3(PLAYER_SPRINT_SPEED, 0.0, 0.0)) },
        )
    )

    // =========================================================================
    // 6. OBSTACLES (STANDARD SOLVABLE)
    // =========================================================================
    add(
        RayFindingScenario(
            name = "obstacle_half_cover_12m",
            category = ScenarioCategory.OBSTACLES_SOLVABLE,
            targetOffset = Vec3(0.0, 0.0, 12.0),
            obstacles = listOf(BlockBox(-2, 0, 10, 2, 0, 10)),
        )
    )
    add(
        RayFindingScenario(
            name = "obstacle_half_cover_22m",
            category = ScenarioCategory.OBSTACLES_SOLVABLE,
            targetOffset = Vec3(0.0, 0.0, 22.0),
            obstacles = listOf(BlockBox(-2, 0, 20, 2, 0, 20)),
        )
    )
    add(
        RayFindingScenario(
            name = "obstacle_overhang_legs_12m",
            category = ScenarioCategory.OBSTACLES_SOLVABLE,
            targetOffset = Vec3(0.0, 0.0, 12.0),
            obstacles = listOf(BlockBox(-2, 1, 10, 2, 3, 10)),
        )
    )
    add(
        RayFindingScenario(
            name = "obstacle_overhang_legs_20m",
            category = ScenarioCategory.OBSTACLES_SOLVABLE,
            targetOffset = Vec3(0.0, 0.0, 20.0),
            obstacles = listOf(BlockBox(-2, 1, 18, 2, 3, 18)),
        )
    )
    add(
        RayFindingScenario(
            name = "obstacle_corner_peek_right_12m",
            category = ScenarioCategory.OBSTACLES_SOLVABLE,
            targetOffset = Vec3(0.25, 0.0, 12.0),
            obstacles = listOf(BlockBox(-4, 0, 10, 0, 3, 10)),
        )
    )
    add(
        RayFindingScenario(
            name = "obstacle_corner_peek_left_22m",
            category = ScenarioCategory.OBSTACLES_SOLVABLE,
            targetOffset = Vec3(-0.25, 0.0, 22.0),
            obstacles = listOf(BlockBox(0, 0, 20, 4, 3, 20)),
        )
    )
    add(
        RayFindingScenario(
            name = "obstacle_arc_over_wall_20m",
            category = ScenarioCategory.OBSTACLES_SOLVABLE,
            targetOffset = Vec3(0.0, 0.0, 20.0),
            obstacles = listOf(BlockBox(-3, 0, 10, 3, 1, 10)),
        )
    )
    add(
        RayFindingScenario(
            name = "obstacle_arc_over_wall_35m",
            category = ScenarioCategory.OBSTACLES_SOLVABLE,
            targetOffset = Vec3(0.0, 0.0, 35.0),
            obstacles = listOf(BlockBox(-3, 0, 17, 3, 2, 17)),
        )
    )
    add(
        RayFindingScenario(
            name = "obstacle_vertical_slit_12m",
            category = ScenarioCategory.OBSTACLES_SOLVABLE,
            targetOffset = Vec3(0.0, 0.0, 12.0),
            obstacles = listOf(BlockBox(-3, 0, 6, 3, 3, 6)),
            cutouts = listOf(BlockBox(0, 0, 6, 0, 3, 6)),
        )
    )
    add(
        RayFindingScenario(
            name = "obstacle_vertical_slit_20m",
            category = ScenarioCategory.OBSTACLES_SOLVABLE,
            targetOffset = Vec3(0.0, 0.0, 20.0),
            obstacles = listOf(BlockBox(-3, 0, 10, 3, 4, 10)),
            cutouts = listOf(BlockBox(0, 0, 10, 0, 4, 10)),
        )
    )
    add(
        RayFindingScenario(
            name = "obstacle_window_1x1_10m",
            category = ScenarioCategory.OBSTACLES_SOLVABLE,
            targetOffset = Vec3(0.0, 0.0, 10.0),
            obstacles = listOf(BlockBox(-3, 0, 5, 3, 3, 5)),
            cutouts = listOf(BlockBox(0, 1, 5, 0, 1, 5)),
        )
    )
    add(
        RayFindingScenario(
            name = "obstacle_window_1x1_18m",
            category = ScenarioCategory.OBSTACLES_SOLVABLE,
            targetOffset = Vec3(0.0, 0.0, 18.0),
            obstacles = listOf(BlockBox(-3, 0, 9, 3, 3, 9)),
            cutouts = listOf(BlockBox(0, 2, 9, 0, 2, 9)),
        )
    )
    add(
        RayFindingScenario(
            name = "obstacle_low_ceiling_15m",
            category = ScenarioCategory.OBSTACLES_SOLVABLE,
            targetOffset = Vec3(0.0, 0.0, 15.0),
            obstacles = listOf(BlockBox(-2, 3, 2, 2, 3, 14)),
        )
    )
    add(
        RayFindingScenario(
            name = "obstacle_low_ceiling_25m",
            category = ScenarioCategory.OBSTACLES_SOLVABLE,
            targetOffset = Vec3(0.0, 0.0, 25.0),
            obstacles = listOf(BlockBox(-2, 3, 2, 2, 3, 24)),
        )
    )

    // =========================================================================
    // 7. OBSTACLES_HARD (Tight gaps, slabs, fences, water, thin peeks, slalom)
    // =========================================================================
    // Razor-thin corner peek: wall covers x<=0, target centered at x=0.35 (only 0.15b exposed!)
    add(
        RayFindingScenario(
            name = "hard_thin_peek_15m",
            category = ScenarioCategory.OBSTACLES_HARD,
            targetOffset = Vec3(0.35, 0.0, 15.0),
            obstacles = listOf(BlockBox(-4, 0, 13, 0, 4, 13)),
        )
    )
    add(
        RayFindingScenario(
            name = "hard_thin_peek_28m",
            category = ScenarioCategory.OBSTACLES_HARD,
            targetOffset = Vec3(-0.35, 0.0, 28.0),
            obstacles = listOf(BlockBox(0, 0, 26, 4, 4, 26)),
        )
    )
    // Close-range corner peek (< 5m)
    add(
        RayFindingScenario(
            name = "hard_close_corner_peek_3.5m",
            category = ScenarioCategory.OBSTACLES_HARD,
            targetOffset = Vec3(0.25, 0.0, 3.5),
            obstacles = listOf(BlockBox(-3, 0, 2, 0, 3, 2)),
        )
    )
    // 0.5-block horizontal slab murder-hole (bottom slab at y+0, top slab at y+1 -> 0.5b gap!)
    add(
        RayFindingScenario(
            name = "hard_slab_gap_12m",
            category = ScenarioCategory.OBSTACLES_HARD,
            targetOffset = Vec3(0.0, 0.0, 12.0),
            obstacles = listOf(
                BlockBox(-3, 0, 6, 3, 0, 6, bottomSlab()),
                BlockBox(-3, 1, 6, 3, 1, 6, topSlab()),
                BlockBox(-3, 2, 6, 3, 3, 6),
            ),
        )
    )
    // Shooting over a fence (1.5b collider height) at 14m
    add(
        RayFindingScenario(
            name = "hard_fence_cover_14m",
            category = ScenarioCategory.OBSTACLES_HARD,
            targetOffset = Vec3(0.0, 0.0, 14.0),
            obstacles = listOf(BlockBox(-2, 0, 12, 2, 0, 12, Blocks.OAK_FENCE.defaultBlockState())),
        )
    )
    // Sneaking target behind 1-block wall (only 0.5b of head visible!)
    add(
        RayFindingScenario(
            name = "hard_sneak_headglitch_18m",
            category = ScenarioCategory.OBSTACLES_HARD,
            targetOffset = Vec3(0.0, 0.0, 18.0),
            targetDimensions = SNEAKING_DIMENSIONS,
            obstacles = listOf(BlockBox(-2, 0, 16, 2, 0, 16)),
        )
    )
    // Double constraint: 1-block wall + ceiling at y+3 (narrow vertical corridor!)
    add(
        RayFindingScenario(
            name = "hard_wall_and_ceiling_20m",
            category = ScenarioCategory.OBSTACLES_HARD,
            targetOffset = Vec3(0.0, 0.0, 20.0),
            obstacles = listOf(
                BlockBox(-3, 0, 10, 3, 1, 10),
                BlockBox(-3, 3, 2, 3, 3, 19),
            ),
        )
    )
    // 1x1 pillar directly on the center sightline (must aim past pillar or over it)
    add(
        RayFindingScenario(
            name = "hard_center_pillar_16m",
            category = ScenarioCategory.OBSTACLES_HARD,
            targetOffset = Vec3(0.0, 0.0, 16.0),
            obstacles = listOf(BlockBox(0, 0, 8, 0, 4, 8)),
        )
    )
    // Water curtain halfway (dragInWater = 0.6 slows arrow mid-flight!)
    add(
        RayFindingScenario(
            name = "hard_water_curtain_16m",
            category = ScenarioCategory.OBSTACLES_HARD,
            targetOffset = Vec3(0.0, 0.0, 16.0),
            obstacles = listOf(BlockBox(-2, 0, 8, 2, 4, 8, Blocks.WATER.defaultBlockState())),
        )
    )
    // High-arc required over 6-block tall wall at 22m
    add(
        RayFindingScenario(
            name = "hard_high_arc_6b_wall_22m",
            category = ScenarioCategory.OBSTACLES_HARD,
            targetOffset = Vec3(0.0, 0.0, 22.0),
            obstacles = listOf(BlockBox(-4, 0, 11, 4, 5, 11)),
        )
    )

    // =========================================================================
    // 8. EXTREME RANGE & ANGLE
    // =========================================================================
    add(RayFindingScenario("extreme_point_blank_0.8m", ScenarioCategory.EXTREME, Vec3(0.0, 0.0, 0.8)))
    add(RayFindingScenario("extreme_point_blank_1.3m", ScenarioCategory.EXTREME, Vec3(0.0, 0.0, 1.3)))
    add(RayFindingScenario("extreme_near_vertical_up_15b", ScenarioCategory.EXTREME, Vec3(1.0, 15.0, 0.0)))
    add(RayFindingScenario("extreme_near_vertical_down_15b", ScenarioCategory.EXTREME, Vec3(1.0, -15.0, 0.0)))
    add(RayFindingScenario("extreme_long_range_85m", ScenarioCategory.EXTREME, Vec3(0.0, 0.0, 85.0)))
    add(RayFindingScenario("extreme_long_range_100m", ScenarioCategory.EXTREME, Vec3(0.0, 0.0, 100.0)))

    // =========================================================================
    // 9. OBSTACLES (COMPLETELY BLOCKED — genuinely unsolvable, even with high arc)
    // =========================================================================
    add(
        RayFindingScenario(
            name = "blocked_roofed_wall_near_15m",
            category = ScenarioCategory.OBSTACLES_BLOCKED,
            targetOffset = Vec3(0.0, 0.0, 15.0),
            obstacles = listOf(
                BlockBox(-4, -1, 2, 4, 6, 2),
                BlockBox(-4, 3, -2, 4, 3, 3),
            ),
        )
    )
    add(
        RayFindingScenario(
            name = "blocked_roofed_wall_midway_20m",
            category = ScenarioCategory.OBSTACLES_BLOCKED,
            targetOffset = Vec3(0.0, 0.0, 20.0),
            obstacles = listOf(
                BlockBox(-5, -1, 10, 5, 6, 10),
                BlockBox(-5, 6, 0, 5, 6, 21),
            ),
        )
    )
    add(
        RayFindingScenario(
            name = "blocked_enclosed_box_12m",
            category = ScenarioCategory.OBSTACLES_BLOCKED,
            targetOffset = Vec3(0.0, 0.0, 12.0),
            obstacles = listOf(BlockBox(-1, -1, 11, 1, 2, 13)),
            cutouts = listOf(BlockBox(0, 0, 12, 0, 1, 12)),
        )
    )
    add(
        RayFindingScenario(
            name = "blocked_roofed_close_4m",
            category = ScenarioCategory.OBSTACLES_BLOCKED,
            targetOffset = Vec3(0.0, 0.0, 4.0),
            obstacles = listOf(
                BlockBox(-3, -1, 2, 3, 4, 2),
                BlockBox(-3, 4, -1, 3, 4, 5),
            ),
        )
    )
}

private fun logEvaluationReport(results: List<ScenarioResult>) {
    val sb = StringBuilder()
    sb.appendLine()
    sb.appendLine("====================================================================================")
    sb.appendLine(" AUTO-BOW RAY-FINDING EVALUATION REPORT (Perfect PositionExtrapolation, 0.0 Spread) ")
    sb.appendLine("====================================================================================")
    sb.appendLine(
        String.format(
            Locale.ROOT,
            "%-24s | %-18s | %-18s | %s",
            "Category",
            "Standard Calc",
            "VerifyHitResult",
            "Std Breakdown (H/W/M/N)",
        )
    )
    sb.appendLine("------------------------------------------------------------------------------------")

    for (cat in ScenarioCategory.entries) {
        val catResults = results.filter { it.scenario.category == cat }
        if (catResults.isEmpty()) continue

        if (cat.solvable) {
            val stdHits = catResults.count { it.standardOutcome == ShotOutcome.HIT }
            val stdWall = catResults.count { it.standardOutcome == ShotOutcome.WALL_HIT }
            val stdMiss = catResults.count { it.standardOutcome == ShotOutcome.MISS }
            val stdNone = catResults.count { it.standardOutcome == ShotOutcome.NO_SOLUTION }
            val verHits = catResults.count { it.verifiedOutcome == ShotOutcome.HIT }
            sb.appendLine(
                String.format(
                    Locale.ROOT,
                    "%-24s | %2d/%-2d (%5.1f%%)    | %2d/%-2d (%5.1f%%)    | H:%-2d W:%-2d M:%-2d N:%-2d",
                    cat.label,
                    stdHits,
                    catResults.size,
                    pct(stdHits, catResults.size),
                    verHits,
                    catResults.size,
                    pct(verHits, catResults.size),
                    stdHits,
                    stdWall,
                    stdMiss,
                    stdNone,
                )
            )
        } else {
            val verTn = catResults.count { it.verifiedOutcome == ShotOutcome.TRUE_NEGATIVE }
            val verFp = catResults.count { it.verifiedOutcome == ShotOutcome.FALSE_POSITIVE }
            sb.appendLine(
                String.format(
                    Locale.ROOT,
                    "%-24s | %-18s | %2d/%-2d (%5.1f%%)    | TN:%-2d FP:%-2d (Rejection)",
                    cat.label,
                    "N/A (ThroughWalls)",
                    verTn,
                    catResults.size,
                    pct(verTn, catResults.size),
                    verTn,
                    verFp,
                )
            )
        }
    }

    val solvableResults = results.filter { it.scenario.category.solvable }
    val blockedResults = results.filter { !it.scenario.category.solvable }

    val totalStdHits = solvableResults.count { it.standardOutcome == ShotOutcome.HIT }
    val totalVerHits = solvableResults.count { it.verifiedOutcome == ShotOutcome.HIT }
    val totalBlockedTn = blockedResults.count { it.verifiedOutcome == ShotOutcome.TRUE_NEGATIVE }
    val totalVerCorrect = totalVerHits + totalBlockedTn

    sb.appendLine("------------------------------------------------------------------------------------")
    sb.appendLine(
        String.format(
            Locale.ROOT,
            "OVERALL SOLVABLE (%2d)    | %2d/%-2d (%5.1f%%)    | %2d/%-2d (%5.1f%%)",
            solvableResults.size,
            totalStdHits,
            solvableResults.size,
            pct(totalStdHits, solvableResults.size),
            totalVerHits,
            solvableResults.size,
            pct(totalVerHits, solvableResults.size),
        )
    )
    sb.appendLine(
        String.format(
            Locale.ROOT,
            "OVERALL COMBINED (%2d)    | %-18s | %2d/%-2d (%5.1f%%)",
            results.size,
            "-",
            totalVerCorrect,
            results.size,
            pct(totalVerCorrect, results.size),
        )
    )
    sb.appendLine("====================================================================================")

    val failures = results.filter { r ->
        if (r.scenario.category.solvable) {
            r.standardOutcome != ShotOutcome.HIT || r.verifiedOutcome != ShotOutcome.HIT
        } else {
            r.verifiedOutcome != ShotOutcome.TRUE_NEGATIVE
        }
    }
    if (failures.isNotEmpty()) {
        sb.appendLine("Detailed Failures (${failures.size}):")
        for (f in failures) {
            val stdDistStr = f.standardMissDist?.takeIf { it.isFinite() && abs(it) > 0.0 }
                ?.let { String.format(Locale.ROOT, " (minDist=%.2fb)", it) } ?: ""
            val verDistStr = f.verifiedMissDist?.takeIf { it.isFinite() && abs(it) > 0.0 }
                ?.let { String.format(Locale.ROOT, " (minDist=%.2fb)", it) } ?: ""
            sb.appendLine(
                String.format(
                    Locale.ROOT,
                    "  [%-20s] %-32s | Std=%-11s%-18s | Ver=%-14s%s",
                    f.scenario.category.name,
                    f.scenario.name,
                    f.standardOutcome.name,
                    stdDistStr,
                    f.verifiedOutcome.name,
                    verDistStr,
                )
            )
        }
        sb.appendLine("====================================================================================")
    }

    val report = sb.toString()
    logger.info(report)
    println(report)
}

private fun pct(part: Int, total: Int): Double = if (total == 0) 0.0 else (part * 100.0) / total
