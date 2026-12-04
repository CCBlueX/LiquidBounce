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
import net.minecraft.core.BlockPos
import net.minecraft.world.entity.EntityDimensions
import net.minecraft.world.entity.EntityTypes
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.Vec3

internal const val PLAYER_WALK_SPEED = 0.215
internal const val PLAYER_SPRINT_SPEED = 0.28
internal const val PLAYER_SPEED2_SPRINT = 0.39

private val PLAYER_DIMENSIONS: EntityDimensions = EntityTypes.PLAYER.dimensions
internal val SNEAKING_DIMENSIONS: EntityDimensions = EntityDimensions.scalable(0.6f, 1.5f)

internal enum class ScenarioCategory(val label: String, val solvable: Boolean) {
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

internal data class BlockBox(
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

internal data class RayFindingScenario(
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

internal fun buildScenarioMatrix(): List<RayFindingScenario> = buildList {
    addStationaryScenarios()
    addStrafingScenarios()
    addLinearMovingScenarios()
    addAirborneMovingScenarios()
    addCoverMovingScenarios()
    addCurvedMovingScenarios()
    addHardMovingScenarios()
    addMovingShooterScenarios()
    addMovingDuelScenarios()
    addLowChargeScenarios()
    addHighChargeScenarios()
    addCoverObstacleScenarios()
    addArcAndSlitScenarios()
    addWindowAndCeilingScenarios()
    addHardPeekScenarios()
    addHardObstacleScenarios()
    addExtremeScenarios()
    addBlockedScenarios()
}

private fun MutableList<RayFindingScenario>.addStationaryScenarios() {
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
}

private fun MutableList<RayFindingScenario>.addStrafingScenarios() {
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
}

private fun MutableList<RayFindingScenario>.addLinearMovingScenarios() {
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
}

private fun MutableList<RayFindingScenario>.addAirborneMovingScenarios() {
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
}

private fun MutableList<RayFindingScenario>.addCoverMovingScenarios() {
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
}

private fun MutableList<RayFindingScenario>.addCurvedMovingScenarios() {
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
}

private fun MutableList<RayFindingScenario>.addHardMovingScenarios() {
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
}

private fun MutableList<RayFindingScenario>.addMovingShooterScenarios() {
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
}

private fun MutableList<RayFindingScenario>.addMovingDuelScenarios() {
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
}
