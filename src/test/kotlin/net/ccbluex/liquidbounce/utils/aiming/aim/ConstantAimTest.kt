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
import net.ccbluex.liquidbounce.config.types.group.ValueGroup
import net.ccbluex.liquidbounce.test.MinecraftBootstrap
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.aiming.point.PointInsideBox
import net.ccbluex.liquidbounce.utils.aiming.point.features.PointProcessorDeadzone
import net.ccbluex.liquidbounce.utils.aiming.point.features.PointProcessorDelay
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import org.joml.Vector2f
import kotlin.math.abs
import kotlin.math.max
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ConstantAimTest {

    companion object {
        init {
            MinecraftBootstrap.ensureInitialized()
        }

        private val GOAL = Rotation(90f, 0f)
        private val SPEEDS_UP = listOf(0f to 10f, 100f to 100f)
    }

    @Suppress("UNCHECKED_CAST")
    private fun aim(
        speed: Float? = null,
        curve: List<Pair<Float, Float>> = listOf(0f to 100f, 100f to 100f),
        acceleration: Float? = null,
        factors: Map<String, Float> = emptyMap(),
    ): ConstantAim {
        lateinit var aim: ConstantAim
        ModeValueGroup<Aim>(null, "Aim", { 0 }, { arrayOf(ConstantAim(it).also { constant -> aim = constant }) })
        val values = aim.containedValues.associateBy { it.name }
        fun range(name: String, value: Float) =
            (values.getValue(name) as Value<ClosedFloatingPointRange<Float>>).set(value..value)
        if (speed != null) {
            range("HorizontalTurnSpeed", speed)
            range("VerticalTurnSpeed", speed)
        }
        if (acceleration != null) {
            range("Acceleration", acceleration)
        }
        val points = curve.mapTo(ArrayList()) { (done, share) -> Vector2f(done, share) }
        (values.getValue("SpeedCurve") as CurveValue).set(points)
        for ((name, factor) in factors) {
            (values.getValue(name) as Value<Float>).set(factor)
        }
        return aim
    }

    private fun ConstantAim.turnOnto(goal: AimGoal): Pair<Int, Float> {
        var view = Rotation(0f, 0f)
        var largest = 0f
        repeat(50) { tick ->
            if (view.rotationDeltaLengthTo(goal.rotation) < 1e-3f) {
                return tick to largest
            }
            val step = turn(view, goal, tick == 0)
            largest = max(largest, abs(step.deltaYaw))
            view = view.add(step.deltaPitch, step.deltaYaw)
        }
        error("never got onto ${goal.rotation}")
    }

    private fun ConstantAim.yawSteps(rotation: Rotation = GOAL): List<Float> {
        var view = Rotation(0f, 0f)
        val goal = AimGoal(rotation, 0f, 0f, false)
        val ticks = ticksToReach(view, goal) + 1
        val steps = (0 until ticks).map { tick ->
            assertEquals(ticks - 1 - tick, ticksToReach(view, goal), "ticksToReach before tick $tick")
            val step = turn(view, goal, tick == 0)
            if (step.deltaYaw != 0f || step.deltaPitch != 0f) {
                assertEquals(ticks - 1 - tick, ticksToReach(view, goal), "ticksToReach after tick $tick")
            }
            view = view.add(step.deltaPitch, step.deltaYaw)
            step.deltaYaw
        }
        assertTrue(view.rotationDeltaLengthTo(rotation) < 1e-3f, "ended at $view")
        return steps
    }

    @Test
    fun `the defaults turn at once`() {
        assertEquals(listOf(90f), aim().yawSteps())
    }

    @Test
    fun `a flat curve takes even steps at the turn speed`() {
        assertEquals(listOf(30f, 30f, 30f), aim(30f).yawSteps())
    }

    @Test
    fun `a curve that rises starts slow and takes longer`() {
        val steps = aim(30f, SPEEDS_UP).yawSteps()
        assertTrue(steps.size > 3, "$steps")
        assertTrue(steps[0] < steps[1] && steps[1] < steps[2], "$steps")
        assertTrue(steps.all { abs(it) <= 30f }, "$steps")
    }

    @Test
    fun `a curve that falls ends slow`() {
        val steps = aim(30f, listOf(0f to 100f, 100f to 10f)).yawSteps()
        assertTrue(steps.size > 3, "$steps")
        assertTrue(steps.last() < steps.first(), "$steps")
        assertTrue(steps.all { abs(it) <= 30f }, "$steps")
    }

    @Test
    fun `the curve runs from where the turn started to the goal, whatever its size`() {
        val long = aim(30f, SPEEDS_UP).yawSteps(Rotation(120f, 0f))
        val short = aim(30f, SPEEDS_UP).yawSteps(Rotation(30f, 0f))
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
        for (curve in curves) {
            for (acceleration in listOf(null, 4f, 25f)) {
                val steps = aim(30f, curve, acceleration).yawSteps(Rotation(90f, 40f))
                assertTrue(steps.all { abs(it) <= 30f }, "$curve, $acceleration: $steps")
            }
        }
    }

    @Test
    fun `acceleration limits how fast a turn speeds up and it still lands on the goal`() {
        val steps = aim(30f, acceleration = 10f).yawSteps()
        listOf(10f, 20f, 30f).forEachIndexed { tick, step -> assertEquals(step, steps[tick], 1e-3f) }
        assertTrue(steps.all { it > 0f }, "turned back: $steps")
        assertEquals(90f, steps.sum(), 1e-3f)
    }

    @Test
    fun `a short turn goes slower`() {
        val aim = aim(30f, factors = mapOf("ShortTurnSpeed" to 0.4f))
        assertEquals(3 to 30f, aim.turnOnto(AimGoal(Rotation(90f, 0f), 0f, 0f, false)))
        val (ticks, largest) = aim.turnOnto(AimGoal(Rotation(45f, 0f), 0f, 0f, false))
        assertEquals(3, ticks)
        assertTrue(largest <= 21f + 1e-3f, "$largest")
        aim(30f, factors = mapOf("ShortTurnSpeed" to 0.4f)).yawSteps(Rotation(45f, 0f))
    }

    @Test
    fun `a turn slows down for far targets and once on target`() {
        val aim = aim(30f, factors = mapOf("FarTargetSpeed" to 0.6f, "OnTargetSpeed" to 0.3f))
        val goal = Rotation(90f, 0f)
        fun ticks(reached: Boolean, distance: Float) =
            aim.turnOnto(AimGoal(goal, 4f, 4f, reached, AimGoal.Kind.ENTITY, distance)).first
        assertEquals(3, ticks(false, 3f))
        assertEquals(4, ticks(false, 4.5f))
        assertEquals(5, ticks(false, 9f))
        assertEquals(10, ticks(true, 3f))
    }

    @Test
    fun `the speed factors change nothing at 1x`() {
        assertEquals(3 to 30f, aim(30f).turnOnto(AimGoal(Rotation(90f, 0f), 4f, 4f, true, AimGoal.Kind.ENTITY, 9f)))
    }

    @Test
    fun `delay and deadzone pass every point through at zero`() {
        val group = ValueGroup("Test")
        val delay = PointProcessorDelay(group)
        val deadzone = PointProcessorDeadzone(group)
        val box = AABB(0.0, 0.0, 0.0, 10.0, 2.0, 1.0)
        for (x in 1..5) {
            val point = PointInsideBox(Vec3(x * 0.05, 1.0, 0.5), box)
            assertEquals(point, delay.process(point, Vec3.ZERO))
            assertEquals(point, deadzone.process(point, Vec3.ZERO))
        }
    }

    @Test
    @Suppress("UNCHECKED_CAST")
    fun `delay holds a moved point for its ticks and deadzone until it moved far enough`() {
        val group = ValueGroup("Test")
        val delay = PointProcessorDelay(group)
        val deadzone = PointProcessorDeadzone(group)
        val values = group.containedValues.associateBy { it.name }
        (values.getValue("Delay") as Value<IntRange>).set(2..2)
        (values.getValue("Deadzone") as Value<ClosedFloatingPointRange<Float>>).set(0.15f..0.15f)
        val box = AABB(0.0, 0.0, 0.0, 10.0, 2.0, 1.0)
        val points = (0..4).map { PointInsideBox(Vec3(it * 0.1, 1.0, 0.5), box) }

        assertEquals(listOf(0, 0, 0, 3, 3), points.map { points.indexOf(delay.process(it, Vec3.ZERO)) })
        deadzone.process(points[0], Vec3.ZERO)
        deadzone.process(points[0], Vec3.ZERO)
        assertEquals(listOf(0, 0, 2, 2, 4), points.map { points.indexOf(deadzone.process(it, Vec3.ZERO)) })
    }

}
