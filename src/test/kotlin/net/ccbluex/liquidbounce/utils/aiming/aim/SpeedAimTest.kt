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
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with LiquidBounce. If not, see <https://www.gnu.org/licenses/>.
 */
package net.ccbluex.liquidbounce.utils.aiming.aim

import net.ccbluex.liquidbounce.config.types.CurveValue
import net.ccbluex.liquidbounce.config.types.Value
import net.ccbluex.liquidbounce.config.types.group.ModeValueGroup
import net.ccbluex.liquidbounce.test.MinecraftBootstrap
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.aiming.data.RotationDelta
import net.ccbluex.liquidbounce.utils.aiming.utils.plus
import org.joml.Vector2f
import kotlin.math.abs
import kotlin.math.max
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SpeedAimTest {

    companion object {
        init {
            MinecraftBootstrap.ensureInitialized()
        }

        private val GOAL = Rotation(90f, 0f)
        private val SPEEDS_UP = listOf(0f to 10f, 100f to 100f)
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T : SpeedAim> aim(create: (ModeValueGroup<*>) -> T, settings: Map<String, Any> = emptyMap()): T {
        lateinit var aim: T
        ModeValueGroup<Aim>(null, "Aim", { 0 }, { arrayOf(create(it).also { created -> aim = created }) })
        val values = aim.containedValues.associateBy { it.name }
        for ((name, value) in settings) {
            when (value) {
                is Float -> (values.getValue(name) as Value<ClosedFloatingPointRange<Float>>).set(value..value)
                is List<*> -> (values.getValue(name) as CurveValue).set(
                    (value as List<Pair<Float, Float>>).mapTo(ArrayList()) { (progress, share) ->
                        Vector2f(progress, share)
                    }
                )
            }
        }
        return aim
    }

    private fun both(name: String, value: Any) = mapOf("Horizontal$name" to value, "Vertical$name" to value)

    private fun constant(speed: Float) = aim({ ConstantAim(it) }, both("TurnSpeed", speed))

    private fun curve(curve: List<Pair<Float, Float>>) =
        aim({ CurveAim(it) }, both("MaxSpeed", 30f) + both("SpeedCurve", curve))

    private fun acceleration(acceleration: Float) =
        aim({ AccelerationAim(it) }, both("MaxSpeed", 30f) + both("Acceleration", acceleration))

    private fun Aim.steps(rotation: Rotation = GOAL): List<RotationDelta> {
        var view = Rotation(0f, 0f)
        val goal = AimGoal(rotation)
        val ticks = ticksToReach(view, goal)
        val steps = mutableListOf<RotationDelta>()
        while (view.rotationDeltaLengthTo(rotation) >= 1e-3f) {
            val left = max(0, ticks - steps.size)
            assertEquals(left, ticksToReach(view, goal), "ticksToReach before tick ${steps.size}")
            val step = turn(view, goal, steps.isEmpty())
            if (step.length() != 0f) {
                assertEquals(left, ticksToReach(view, goal), "ticksToReach after tick ${steps.size}")
            }
            steps += step
            view += step
            assertEquals(steps.size > ticks, view.isRotationDeltaCloseTo(rotation), "after $ticks ticks: $steps")
            assertTrue(steps.size < 80, "still at $view")
        }
        return steps
    }

    private fun Aim.yawSteps(rotation: Rotation = GOAL) = steps(rotation).map { it.deltaYaw }

    @Test
    fun `Constant turns at once by default and in even steps at a lower speed`() {
        assertEquals(listOf(90f), aim({ ConstantAim(it) }).yawSteps())
        assertEquals(listOf(30f, 30f, 30f), constant(30f).yawSteps())
    }

    @Test
    fun `Constant turns each direction at its own speed`() {
        val even = constant(30f).steps(Rotation(60f, 60f))
        assertTrue(even.all { abs(it.deltaYaw - it.deltaPitch) < 1e-3f }, "$even")

        val speeds = mapOf("HorizontalTurnSpeed" to 30f, "VerticalTurnSpeed" to 10f)
        val slowPitch = aim({ ConstantAim(it) }, speeds).steps(Rotation(60f, 60f))
        assertTrue(slowPitch.first().deltaPitch < slowPitch.first().deltaYaw / 2, "$slowPitch")
    }

    @Test
    fun `a curve that rises starts slow and takes longer`() {
        val steps = curve(SPEEDS_UP).yawSteps()
        assertTrue(steps.size > 3, "$steps")
        assertTrue(steps[0] < steps[1] && steps[1] < steps[2], "$steps")
        assertTrue(steps.all { abs(it) <= 30f }, "$steps")
    }

    @Test
    fun `a curve that falls ends slow`() {
        val steps = curve(listOf(0f to 100f, 100f to 10f)).yawSteps()
        assertTrue(steps.size > 3, "$steps")
        assertTrue(steps.last() < steps.first(), "$steps")
        assertTrue(steps.all { abs(it) <= 30f }, "$steps")
    }

    @Test
    fun `the curve runs from where the turn started to the goal, whatever its size`() {
        val long = curve(SPEEDS_UP).yawSteps(Rotation(120f, 0f))
        val short = curve(SPEEDS_UP).yawSteps(Rotation(30f, 0f))
        assertEquals(3f, long.first(), 1e-3f)
        assertEquals(3f, short.first(), 1e-3f)
        assertTrue(short[2] > long[2] * 2, "the short turn is no further along the curve: $short, $long")
    }

    @Test
    fun `ticksToReach agrees with every curve and acceleration`() {
        val curves = listOf(
            SPEEDS_UP,
            listOf(0f to 100f, 100f to 10f),
            listOf(0f to 20f, 40f to 100f, 100f to 20f),
            listOf(0f to 100f, 50f to 5f, 100f to 100f),
            listOf(0f to 5f, 30f to 60f, 60f to 100f, 100f to 5f),
        )
        for (aim in curves.map { curve(it) } + listOf(4f, 25f).map { acceleration(it) }) {
            val steps = aim.yawSteps(Rotation(90f, 40f))
            assertTrue(steps.all { abs(it) <= 30f }, "${aim.name}: $steps")
        }
    }

    @Test
    fun `acceleration limits how fast a turn speeds up and it still lands on the goal`() {
        val steps = acceleration(10f).yawSteps()
        listOf(10f, 20f, 30f).forEachIndexed { tick, step -> assertEquals(step, steps[tick], 1e-3f) }
        assertTrue(steps.all { it > 0f }, "turned back: $steps")
        assertEquals(90f, steps.sum(), 1e-3f)

        val first = aim({ AccelerationAim(it) }).turn(Rotation(0f, 0f), AimGoal(GOAL), true)
        assertTrue(first.deltaYaw in 20f..25f, "the default starts with ${first.deltaYaw} degrees")
    }

    @Test
    fun `a view that is a mouse step off is there`() {
        val aim = aim({ ConstantAim(it) })
        val from = Rotation(0f, 0f)
        aim.turn(from, AimGoal(GOAL), true)
        assertEquals(0, aim.ticksToReach(from, AimGoal(Rotation(89.85f, 0.15f))))
    }

    @Test
    fun `a turn that never gets there ends the count`() {
        assertEquals(79, constant(0f).ticksToReach(Rotation(0f, 0f), AimGoal(GOAL)))
    }

    @Test
    fun `Acceleration keeps its yaw speed when the pitch is stopped at 90`() {
        val aim = aim({ AccelerationAim(it) }, both("Acceleration", 20f))
        var view = Rotation(0f, 30f)
        val yawSteps = listOf(90f, 90f, 70f, 70f).mapIndexed { tick, pitch ->
            val step = aim.turn(view, AimGoal(Rotation(170f, pitch)), tick == 0)
            view += step
            step.deltaYaw
        }
        assertTrue(yawSteps[3] > 40f, "$yawSteps")
    }

    @Test
    fun `each direction has its own acceleration and curve`() {
        val thrusts = both("MaxSpeed", 30f) + mapOf("HorizontalAcceleration" to 180f, "VerticalAcceleration" to 2f)
        val heavyPitch = aim({ AccelerationAim(it) }, thrusts).steps(Rotation(60f, 60f))
        assertEquals(2f, heavyPitch.first().deltaPitch, 1e-3f)
        assertTrue(heavyPitch.first().deltaYaw > 20f, "$heavyPitch")

        val curves = both("MaxSpeed", 30f) + mapOf("VerticalSpeedCurve" to SPEEDS_UP)
        val latePitch = aim({ CurveAim(it) }, curves).steps(Rotation(60f, 60f))
        assertTrue(latePitch.first().deltaPitch < latePitch.first().deltaYaw / 5, "$latePitch")
    }

}
