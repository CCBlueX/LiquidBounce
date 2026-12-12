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
package net.ccbluex.liquidbounce.utils.aiming.aim

import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.aiming.data.RotationDelta
import java.util.Random
import kotlin.math.abs
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PursuitTest {

    private val width = 11f

    private fun run(
        seed: Long,
        ticks: Int,
        precision: Float = 0.4f,
        isOn: (goal: Float, yaw: Float) -> Boolean = { goal, yaw -> abs(goal - yaw) < width / 2 },
        goal: (Int) -> Float,
    ): List<Pair<RotationDelta, Boolean>> {
        val pursuit = Pursuit(Random(seed)).apply {
            this.precision = precision
            reset()
        }
        var yaw = 0f
        var pitch = 0f
        return List(ticks) { tick ->
            val goalYaw = goal(tick)
            val goalState = AimGoal(Rotation(goalYaw, 0f), width, 30f, isOn(goalYaw, yaw), AimGoal.Kind.ENTITY)
            val delta = pursuit.step(Rotation(yaw, pitch), goalState, 0.15f)
            yaw += delta.deltaYaw
            pitch += delta.deltaPitch
            delta to isOn(goalYaw, yaw)
        }
    }

    private fun strafing(tick: Int): Float {
        val leg = tick % 34
        return 30f + 4.2f * if (leg < 17) leg else 34 - leg
    }

    @Test
    fun `the same seed turns the same way`() {
        assertEquals(run(7, 300, goal = ::strafing), run(7, 300, goal = ::strafing))
    }

    @Test
    fun `a strafing target stays in the view without a flick`() {
        repeat(10) { seed ->
            for ((precision, share) in listOf(0.4f to 0.5f, 1f to 0.75f)) {
                val fight = run(seed.toLong(), 400, precision, goal = ::strafing).drop(20)
                val onTarget = fight.count { (_, isOnTarget) -> isOnTarget } / fight.size.toFloat()
                val largest = fight.maxOf { (delta, _) -> abs(delta.deltaYaw) }
                assertTrue(onTarget > share, "seed $seed, precision $precision: on the target ${onTarget * 100} %")
                assertTrue(largest < 15f, "seed $seed, precision $precision: $largest degrees in a tick")
            }
        }
    }

    @Test
    fun `a target that stands still is rested on`() {
        repeat(10) { seed ->
            val turns = run(seed.toLong(), 60) { 60f }
            assertTrue(turns.takeLast(20).all { (delta, isOnTarget) ->
                isOnTarget && delta.deltaYaw == 0f && delta.deltaPitch == 0f
            }, "seed $seed")
        }
    }

    @Test
    fun `a goal at the edge of the target is turned onto, not rested beside`() {
        val isOn = { goal: Float, yaw: Float -> yaw - goal in -width * 0.1f..width * 0.9f }
        repeat(10) { seed ->
            val still = run(seed.toLong(), 60, isOn = isOn) { 60f }
            assertTrue(still.takeLast(20).all { (_, isOnTarget) -> isOnTarget }, "seed $seed rests beside the target")
        }
    }

    @Test
    fun `a new target is reacted to before the view turns`() {
        repeat(20) { seed ->
            val first = run(seed.toLong(), 20) { 60f }.indexOfFirst { (delta, _) -> delta.deltaYaw != 0f }
            assertTrue(first in 2..4, "seed $seed turns at tick $first")
        }
    }

    @Test
    fun `a far turn speeds up before it slows down`() {
        repeat(20) { seed ->
            val steps = run(seed.toLong(), 20) { 60f }.map { (delta, _) -> delta.deltaYaw }.filter { it != 0f }
            assertTrue(steps.first() < steps.max(), "seed $seed starts at its top speed: $steps")
            assertTrue(steps.max() < 30f, "seed $seed turns ${steps.max()} degrees in a tick")
        }
    }

    @Test
    fun `switching to an opposite target does not carry stale momentum`() {
        repeat(20) { seed ->
            val stream = run(seed.toLong(), 40, precision = 0.8f) { tick ->
                if (tick < 15) 30f + tick * 4f else -45f
            }
            val afterSwitch = stream.drop(15).map { (delta, _) -> delta.deltaYaw }
            val firstMove = afterSwitch.firstOrNull { it != 0f } ?: 0f
            assertTrue(firstMove < 0f, "seed $seed moved in old direction after target switch: $afterSwitch")
        }
    }

    @Test
    fun `higher precision tracks a jumping and strafing target more tightly`() {
        fun hitRate(precision: Float): Float {
            var hits = 0
            var total = 0
            repeat(10) { seed ->
                val pursuit = Pursuit(Random(seed.toLong())).apply {
                    this.precision = precision
                    reset()
                }
                var yaw = 0f
                var pitch = 0f
                for (tick in 0 until 200) {
                    val goalYaw = strafing(tick)
                    val goalPitch = -12f * sin(tick / 5f)
                    val onTarget = abs(goalYaw - yaw) < width / 2 && abs(goalPitch - pitch) < 8f
                    val goal = AimGoal(Rotation(goalYaw, goalPitch), width, 16f, onTarget, AimGoal.Kind.ENTITY)
                    val delta = pursuit.step(Rotation(yaw, pitch), goal, 0.15f)
                    yaw += delta.deltaYaw
                    pitch += delta.deltaPitch
                    if (tick >= 20) {
                        total++
                        if (abs(goalYaw - yaw) < width / 2 && abs(goalPitch - pitch) < 8f) {
                            hits++
                        }
                    }
                }
            }
            return hits.toFloat() / total
        }

        val casual = hitRate(0.4f)
        val sharp = hitRate(0.95f)
        assertTrue(sharp > casual + 0.08f, "sharp ($sharp) did not beat casual ($casual)")
    }

}
