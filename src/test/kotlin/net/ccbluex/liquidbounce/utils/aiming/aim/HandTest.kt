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
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HandTest {

    private val step = 0.15f

    private fun run(
        seed: Long,
        ticks: Int,
        width: Float,
        start: Pair<Float, Float> = 0f to 0f,
        kind: AimGoal.Kind = AimGoal.Kind.ENTITY,
        goal: (Int) -> Pair<Float, Float>,
    ): List<Pair<RotationDelta, Boolean>> {
        val hand = Hand(Random(seed)).apply { reset(kind) }
        var (yaw, pitch) = start
        val margin = if (width > 0f) width / 2 else step / 2
        return List(ticks) { tick ->
            val (goalYaw, goalPitch) = goal(tick)
            val reached = abs(goalYaw - yaw) < margin && abs(goalPitch - pitch) < margin
            val goalState = AimGoal(Rotation(goalYaw, goalPitch), width, width, reached, kind)
            val delta = hand.step(Rotation(yaw, pitch), goalState, step)
            yaw += delta.deltaYaw
            pitch += delta.deltaPitch
            delta to (abs(goalYaw - yaw) < margin && abs(goalPitch - pitch) < margin)
        }
    }

    @Test
    fun `the same seed turns the same way`() {
        val strafing = { tick: Int -> 30f + tick * 2f to 5f * sin(tick / 9f) }
        assertEquals(run(7, 300, 8f, goal = strafing), run(7, 300, 8f, goal = strafing))
    }

    @Test
    fun `a block is turned to without the reaction an entity needs`() {
        repeat(20) { seed ->
            fun firstTurn(kind: AimGoal.Kind) = run(seed.toLong(), 20, 2f, kind = kind) { 60f to 30f }
                .indexOfFirst { (delta, _) -> delta.deltaYaw != 0f }
            val hand = Hand(Random(0))
            assertTrue(firstTurn(AimGoal.Kind.ENTITY) >= hand.reaction.first, "seed $seed")
            assertTrue(firstTurn(AimGoal.Kind.BLOCK) <= hand.reactionFor(AimGoal.Kind.BLOCK).last, "seed $seed")
        }
    }

    @Test
    fun `a rehearsed turn goes at once, round and back`() {
        repeat(20) { seed ->
            val turns = run(seed.toLong(), 12, 20f, kind = AimGoal.Kind.FLICK) { tick ->
                if (tick < 6) 170f to 70f else 0f to 0f
            }
            assertTrue(turns[0].first.deltaYaw > 0f, "seed $seed turned round late")
            assertTrue(turns[6].first.deltaYaw < 0f, "seed $seed turned back late")
        }
    }

    @Test
    fun `letting go is reacted to once, however the camera turns afterwards`() {
        repeat(20) { seed ->
            val stream = run(seed.toLong(), 40, 0f, kind = AimGoal.Kind.CAMERA) { tick -> 90f + tick * 12f to 0f }
            val first = stream.indexOfFirst { (delta, _) -> delta.deltaYaw != 0f }
            assertTrue(first in 0..Hand(Random(0)).reaction.last + 1, "seed $seed first turned after $first ticks")
        }
    }

    @Test
    fun `silent camera hand-back returns smoothly and promptly`() {
        repeat(20) { seed ->
            val stationary = run(seed.toLong(), 30, 0f, kind = AimGoal.Kind.CAMERA) { 90f to -25f }
            val arrived = stationary.indexOfFirst { (_, onTarget) -> onTarget }
            val largest = stationary.maxOf { (delta, _) -> abs(delta.deltaYaw) }
            assertTrue(arrived in 2..20, "seed $seed stationary return arrived at tick $arrived")
            assertTrue(largest < 90f * 0.7f, "seed $seed jumped $largest degrees in one tick")
        }
    }

    @Test
    fun `silent camera hand-back catches a turning camera`() {
        repeat(20) { seed ->
            val caughtAt = ticksToCatchTurningCamera(seed.toLong())
            assertTrue(caughtAt in 2..20, "seed $seed never caught the moving camera (caughtAt=$caughtAt)")
        }
    }

    private fun ticksToCatchTurningCamera(seed: Long): Int {
        val hand = Hand(Random(seed)).apply { reset(AimGoal.Kind.CAMERA) }
        var yaw = 0f
        var pitch = 0f
        var yawCaught = false
        var pitchCaught = false
        for (tick in 0 until 40) {
            val goalYaw = 70f + tick * 8f
            val goalPitch = -15f + tick * 0.5f
            if (yawCaught) yaw = goalYaw
            if (pitchCaught) pitch = goalPitch
            val delta = hand.step(
                Rotation(yaw, pitch),
                AimGoal(Rotation(goalYaw, goalPitch), 0f, 0f, false, AimGoal.Kind.CAMERA),
                step,
            )
            yawCaught = yawCaught || crossed(goalYaw - yaw, goalYaw - (yaw + delta.deltaYaw))
            pitchCaught = pitchCaught || crossed(goalPitch - pitch, goalPitch - (pitch + delta.deltaPitch))
            yaw = if (yawCaught) goalYaw else yaw + delta.deltaYaw
            pitch = if (pitchCaught) goalPitch else pitch + delta.deltaPitch
            if (yawCaught && pitchCaught) {
                return tick
            }
        }
        return -1
    }

    private fun crossed(before: Float, after: Float) = abs(after) < step / 2 || before * after < 0f

    @Test
    fun `switching between blocks settles on the next block without dead stalls`() {
        repeat(20) { seed ->
            val stream = run(seed.toLong(), 30, 6f, kind = AimGoal.Kind.BLOCK) { tick ->
                if (tick < 10) 45f to 75f else 65f to 78f
            }
            val firstLanded = stream.take(10).indexOfFirst { (_, onTarget) -> onTarget }
            val secondLanded = stream.drop(10).indexOfFirst { (_, onTarget) -> onTarget }
            assertTrue(firstLanded in 0..8, "seed $seed took $firstLanded ticks for first block")
            assertTrue(secondLanded in 0..6, "seed $seed took $secondLanded ticks for second block")
        }
    }

    @Test
    fun `every turn is whole mouse steps`() {
        for ((delta, _) in run(3, 300, 8f) { tick -> 40f + tick * 3.3f to 12f * sin(tick / 7f) }) {
            for (degrees in floatArrayOf(delta.deltaYaw, delta.deltaPitch)) {
                val counts = degrees / step
                assertTrue(abs(counts - counts.roundToInt()) < 1e-3f, "$degrees is not a whole number of steps")
            }
        }
    }

    @Test
    fun `a flick lands on the target within its time and then holds still`() {
        repeat(20) { seed ->
            val hand = Hand(Random(0))
            val limit = hand.reaction.last + hand.ticksFor(90.55f, 8f)
            val stream = run(seed.toLong(), 60, 8f) { 90f to 10f }
            val landed = stream.indexOfFirst { (_, onTarget) -> onTarget }
            assertTrue(landed in 0..limit + 2, "seed $seed landed after $landed ticks, allowed $limit")
            assertTrue(
                stream.drop(landed + 12).all { (delta, _) -> delta.deltaYaw == 0f && delta.deltaPitch == 0f },
                "seed $seed kept moving on a target that stands still",
            )
        }
    }

    @Test
    fun `a bare rotation is reached to half a step and held`() {
        repeat(20) { seed ->
            val stream = run(seed.toLong(), 80, 0f) { -135f to -40f }
            assertTrue(stream.takeLast(15).all { (_, onTarget) -> onTarget }, "seed $seed did not arrive")
            assertTrue(
                stream.takeLast(15).all { (delta, _) -> delta.deltaYaw == 0f && delta.deltaPitch == 0f },
                "seed $seed dithered on the goal",
            )
        }
    }

    @Test
    fun `a bare rotation less than a step away is still reached`() {
        repeat(20) { seed ->
            val stream = run(seed.toLong(), 30, 0f, start = 0.11f to -0.12f) { 0f to 0f }
            assertTrue(stream.takeLast(10).all { (_, onTarget) -> onTarget }, "seed $seed stopped short of the goal")
        }
    }

    @Test
    fun `a turn onto a box never comes to lie on its goal point to the count`() {
        repeat(200) { seed ->
            var yaw = 135f - (400 + seed) * step
            for ((delta, _) in run(seed.toLong(), 40, 3f, yaw to 0f, AimGoal.Kind.BLOCK) { 135f to 75f }) {
                yaw += delta.deltaYaw
                assertTrue(delta.deltaYaw == 0f || abs(yaw - 135f) >= step / 2, "seed $seed turned onto the goal")
            }
        }
    }

    @Test
    fun `a block missed by less than a count is met by a count towards its point`() {
        repeat(40) { seed ->
            val hand = Hand(Random(seed.toLong())).apply { reset(AimGoal.Kind.BLOCK) }
            var yaw = 90.15f
            var pitch = if (seed % 2 == 0) 82.65f else 82.62f
            fun isMet() = pitch <= 82.58f && abs(yaw - 90f) < 10f
            repeat(20) {
                val goal = AimGoal(Rotation(90f, 82.57f), 20f, 12f, isMet(), AimGoal.Kind.BLOCK)
                val delta = hand.step(Rotation(yaw, pitch), goal, step)
                yaw += delta.deltaYaw
                pitch += delta.deltaPitch
            }
            assertTrue(isMet(), "seed $seed rests at $yaw/$pitch, off the block")
        }
    }

    @Test
    fun `a strafing target is kept in sight`() {
        repeat(10) { seed ->
            val stream = run(seed.toLong(), 400, 9f) { tick ->
                val phase = tick % 40
                (if (phase < 20) phase * 2.5f else (40 - phase) * 2.5f) to 4f * sin(tick / 11f)
            }.drop(40)
            val inSight = stream.count { (_, onTarget) -> onTarget }.toFloat() / stream.size
            assertTrue(inSight > 0.5f, "seed $seed kept the target in sight only ${inSight * 100}% of the time")
        }
    }

    @Test
    fun `a moving target is followed in bursts, not at a steady speed`() {
        repeat(10) { seed ->
            val stream = run(seed.toLong(), 400, 9f) { tick -> tick * 3.5f to 0f }.drop(40)
            stream.map { (delta, _) -> abs(delta.deltaYaw) }.windowed(10).forEach { window ->
                val steady = window.count { yaw -> yaw > 2.5f && abs(yaw - window.first()) < 2f }
                assertTrue(steady <= 8, "seed $seed turned steadily: $window")
            }
            val slow = stream.count { (delta, _) -> abs(delta.deltaYaw) < 1f }.toFloat() / stream.size
            assertTrue(slow > 0.1f, "seed $seed never slowed down: ${slow * 100}% slow ticks")
        }
    }

}
