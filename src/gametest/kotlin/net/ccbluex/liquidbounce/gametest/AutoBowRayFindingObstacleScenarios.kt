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

import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.SlabBlock
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.properties.SlabType
import net.minecraft.world.phys.Vec3

private fun bottomSlab(): BlockState = Blocks.STONE_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.BOTTOM)
private fun topSlab(): BlockState = Blocks.STONE_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.TOP)

internal fun MutableList<RayFindingScenario>.addLowChargeScenarios() {
    // =========================================================================
    // 5. BOW CHARGE LEVELS (All physically reachable!)
    // =========================================================================
    add(
        RayFindingScenario(
            "charge_5t_stationary_3.5m",
            ScenarioCategory.CHARGE_LEVELS,
            Vec3(0.0, 0.0, 3.5),
            chargeTicks = 5,
        )
    )
    add(
        RayFindingScenario(
            "charge_5t_stationary_5.0m",
            ScenarioCategory.CHARGE_LEVELS,
            Vec3(0.0, 0.0, 5.0),
            chargeTicks = 5,
        )
    )
    add(
        RayFindingScenario(
            "charge_7t_stationary_8m",
            ScenarioCategory.CHARGE_LEVELS,
            Vec3(0.0, 0.0, 8.0),
            chargeTicks = 7,
        )
    )
    add(
        RayFindingScenario(
            "charge_7t_stationary_12m",
            ScenarioCategory.CHARGE_LEVELS,
            Vec3(0.0, 0.0, 12.0),
            chargeTicks = 7,
        )
    )
}

internal fun MutableList<RayFindingScenario>.addHighChargeScenarios() {
    add(
        RayFindingScenario(
            "charge_10t_stationary_4m",
            ScenarioCategory.CHARGE_LEVELS,
            Vec3(0.0, 0.0, 4.0),
            chargeTicks = 10,
        )
    )
    add(
        RayFindingScenario(
            "charge_10t_stationary_12m",
            ScenarioCategory.CHARGE_LEVELS,
            Vec3(0.0, 0.0, 12.0),
            chargeTicks = 10,
        )
    )
    add(
        RayFindingScenario(
            "charge_10t_stationary_25m",
            ScenarioCategory.CHARGE_LEVELS,
            Vec3(0.0, 0.0, 25.0),
            chargeTicks = 10,
        )
    )
    add(
        RayFindingScenario(
            name = "charge_10t_moving_15m",
            category = ScenarioCategory.CHARGE_LEVELS,
            targetOffset = Vec3(-2.0, 0.0, 15.0),
            chargeTicks = 10,
            extrapolationFactory = { linearExtrapolation(it, Vec3(PLAYER_WALK_SPEED, 0.0, 0.0)) },
        )
    )
    add(
        RayFindingScenario(
            "charge_15t_stationary_15m",
            ScenarioCategory.CHARGE_LEVELS,
            Vec3(0.0, 0.0, 15.0),
            chargeTicks = 15,
        )
    )
    add(
        RayFindingScenario(
            "charge_15t_stationary_30m",
            ScenarioCategory.CHARGE_LEVELS,
            Vec3(0.0, 0.0, 30.0),
            chargeTicks = 15,
        )
    )
    add(
        RayFindingScenario(
            name = "charge_15t_moving_20m",
            category = ScenarioCategory.CHARGE_LEVELS,
            targetOffset = Vec3(-3.0, 0.0, 20.0),
            chargeTicks = 15,
            extrapolationFactory = { linearExtrapolation(it, Vec3(PLAYER_SPRINT_SPEED, 0.0, 0.0)) },
        )
    )
}

internal fun MutableList<RayFindingScenario>.addCoverObstacleScenarios() {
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
}

internal fun MutableList<RayFindingScenario>.addArcAndSlitScenarios() {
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
}

internal fun MutableList<RayFindingScenario>.addWindowAndCeilingScenarios() {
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
}

internal fun MutableList<RayFindingScenario>.addHardPeekScenarios() {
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
}

internal fun MutableList<RayFindingScenario>.addHardObstacleScenarios() {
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
}

internal fun MutableList<RayFindingScenario>.addExtremeScenarios() {
    // =========================================================================
    // 8. EXTREME RANGE & ANGLE
    // =========================================================================
    add(RayFindingScenario("extreme_point_blank_0.8m", ScenarioCategory.EXTREME, Vec3(0.0, 0.0, 0.8)))
    add(RayFindingScenario("extreme_point_blank_1.3m", ScenarioCategory.EXTREME, Vec3(0.0, 0.0, 1.3)))
    add(RayFindingScenario("extreme_near_vertical_up_15b", ScenarioCategory.EXTREME, Vec3(1.0, 15.0, 0.0)))
    add(RayFindingScenario("extreme_near_vertical_down_15b", ScenarioCategory.EXTREME, Vec3(1.0, -15.0, 0.0)))
    add(RayFindingScenario("extreme_long_range_85m", ScenarioCategory.EXTREME, Vec3(0.0, 0.0, 85.0)))
    add(RayFindingScenario("extreme_long_range_100m", ScenarioCategory.EXTREME, Vec3(0.0, 0.0, 100.0)))
}

internal fun MutableList<RayFindingScenario>.addBlockedScenarios() {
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
