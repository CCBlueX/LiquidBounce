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

import net.ccbluex.liquidbounce.config.types.group.ModeValueGroup
import net.ccbluex.liquidbounce.test.MinecraftBootstrap
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HumanAimTest {

    companion object {
        init {
            MinecraftBootstrap.ensureInitialized()
        }
    }

    private fun aim(): HumanAim {
        lateinit var aim: HumanAim
        ModeValueGroup<Aim>(null, "Aim", { 0 }, { arrayOf(HumanAim(it).also { created -> aim = created }) })
        return aim
    }

    @Test
    fun `a rotation without a surface is met exactly`() {
        repeat(50) {
            val aim = aim()
            val goal = AimGoal(Rotation(40f, 20f))
            var view = Rotation(0f, 0f)
            repeat(80) { tick ->
                val turn = aim.turn(view, goal, isFresh = tick == 0)
                view = view.add(x = turn.deltaPitch, y = turn.deltaYaw)
            }
            assertEquals(goal.rotation, view)
        }
    }

    @Test
    fun `a place is held while it moves through the view`() {
        repeat(50) {
            val aim = aim()
            var view = Rotation(0f, 0f)
            repeat(80) { tick ->
                val goal = AimGoal(Rotation(30f + 4f * tick, 10f), 12f, 6f)
                val turn = aim.turn(view, goal, isFresh = tick == 0)
                view = view.add(x = turn.deltaPitch, y = turn.deltaYaw)
                val left = view.rotationDeltaTo(goal.rotation).length()
                assertTrue(tick < 50 || left < 3f, "the view was $left° away after $tick ticks")
            }
        }
    }

    @Test
    fun `flat and narrow sides are always reached`() {
        for ((width, height) in listOf(40f to 4f, 40f to 12f, 2.4f to 18f, 18f to 1f)) {
            val goal = AimGoal(Rotation(50f, 30f), width, height)
            val slowest = List(200) {
                val aim = aim()
                var view = Rotation(0f, 0f)
                (1..60).first { tick ->
                    val turn = aim.turn(view, goal, isFresh = tick == 1)
                    view = view.add(x = turn.deltaPitch, y = turn.deltaYaw)
                    val left = view.rotationDeltaTo(goal.rotation)
                    tick == 60 || abs(left.deltaYaw) <= width / 2 && abs(left.deltaPitch) <= height / 2
                }
            }.max()
            assertTrue(slowest < 60, "a side of $width° by $height° was not reached")
        }
    }

    @Test
    fun `most turns arrive within the expected ticks`() {
        for ((distance, width) in listOf(20f to 12f, 60f to 12f, 90f to 24f, 40f to 0f, 90f to 0f)) {
            val goal = AimGoal(Rotation(distance, 0f), width, width)
            val arrivals = List(200) {
                val aim = aim()
                var view = Rotation(0f, 0f)
                (1..40).first { tick ->
                    val turn = aim.turn(view, goal, isFresh = tick == 1)
                    view = view.add(x = turn.deltaPitch, y = turn.deltaYaw)
                    tick == 40 || view.rotationDeltaTo(goal.rotation).length() <= width / 2
                }
            }
            val expected = aim().ticksToReach(Rotation(0f, 0f), goal)
            val inTime = arrivals.count { it <= expected }
            assertTrue(inTime >= 150, "$distance° to $width°: $inTime of 200 within $expected ticks")
            assertTrue(expected < 25, "$distance° to $width° is expected to take $expected ticks")
        }
    }

}
