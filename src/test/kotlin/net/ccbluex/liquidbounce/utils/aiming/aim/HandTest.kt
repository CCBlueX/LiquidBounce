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
import org.junit.jupiter.api.Assertions.assertArrayEquals
import java.util.Random
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertTrue

class HandTest {

    @Test
    fun `the network computes what it was fitted with`() {
        val memory = HandNetwork.rest()
        val golden = checkNotNull(javaClass.getResource("hand.golden")).readText().trim().lines()
        for (line in golden) {
            val (features, expected) = line.split("|").map { side ->
                side.split(" ").map(String::toFloat).toFloatArray()
            }
            assertArrayEquals(expected, HandNetwork.step(features, memory), 2e-3f)
        }
    }

    private fun arrivals(isKnown: Boolean) = List(200) { seed ->
        var view = Rotation(0f, 0f)
        val goal = Rotation(if (seed % 2 == 0) 30f else -30f, 5f)
        val hand = Hand(Random(seed.toLong()))
        (1..40).first { tick ->
            val turn = hand.turn(view, AimGoal(goal, 10f, 10f), isKnown)
            view = view.add(x = turn.deltaPitch, y = turn.deltaYaw)
            tick == 40 || view.rotationDeltaTo(goal).length() < 5f
        }
    }.sorted()

    @Test
    fun `a new target is reached like a person would`() {
        val arrivals = arrivals(isKnown = false)
        assertTrue(arrivals[100] in 5..9, "half of the turns arrived after ${arrivals[100]} ticks")
        assertTrue(arrivals[195] < 25, "a turn took ${arrivals[195]} ticks")
        assertTrue(arrivals[5] >= 5, "a turn arrived after ${arrivals[5]} ticks, before a person could react")
    }

    @Test
    fun `a known target needs no reaction`() {
        val sooner = arrivals(isKnown = false).average() - arrivals(isKnown = true).average()
        assertTrue(sooner in 1.5..4.0, "a known target was reached $sooner ticks sooner")
    }

    @Test
    fun `nothing rests beside a small target`() {
        val step = 0.6f
        val slowest = (0 until 2000).maxOf { seed ->
            var view = Rotation(0f, 0f)
            val goal = Rotation(20f, 10f)
            val hand = Hand(Random(seed.toLong()))
            (1..200).first { tick ->
                val turn = hand.turn(view, AimGoal(goal, 3.6f, 3.6f), isKnown = false)
                view = Rotation(
                    view.yaw + (turn.deltaYaw / step).roundToInt() * step,
                    view.pitch + (turn.deltaPitch / step).roundToInt() * step,
                )
                val left = view.rotationDeltaTo(goal)
                tick == 200 || abs(left.deltaYaw) <= 1.8f && abs(left.deltaPitch) <= 1.8f
            }
        }
        assertTrue(slowest < 30, "a turn took $slowest ticks")
    }

    @Test
    fun `no turn is faster than a person's`() {
        val fastest = (0 until 100).maxOf { seed ->
            var view = Rotation(0f, 0f)
            val hand = Hand(Random(seed.toLong()))
            (1..10).maxOf {
                val turn = hand.turn(view, AimGoal(Rotation(170f, 0f), 10f, 10f), isKnown = true)
                view = view.add(x = turn.deltaPitch, y = turn.deltaYaw)
                turn.length()
            }
        }
        assertTrue(fastest in 45f..75.5f, "the fastest turn was $fastest°")
    }

    @Test
    fun `a strafing target stays in the view`() {
        val onTarget = List(40) { seed ->
            var view = Rotation(0f, 0f)
            val hand = Hand(Random(seed.toLong()))
            (0 until 200).count { tick ->
                val goal = Rotation(18f * sin(tick * 0.12f + seed), 4f)
                val turn = hand.turn(view, AimGoal(goal, 12f, 40f), isKnown = false)
                view = view.add(x = turn.deltaPitch, y = turn.deltaYaw)
                abs(view.rotationDeltaTo(goal).deltaYaw) < 6f
            } / 200f
        }.average()
        assertTrue(onTarget > 0.7, "the view was on the target $onTarget of the time")
    }

}
