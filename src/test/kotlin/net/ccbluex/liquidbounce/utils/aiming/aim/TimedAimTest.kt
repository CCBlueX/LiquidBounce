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
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TimedAimTest {

    private fun <T : Aim> aim(create: (ModeValueGroup<Aim>) -> T): T {
        lateinit var aim: T
        ModeValueGroup<Aim>(null, "Aim", { 0 }, { arrayOf(create(it).also { created -> aim = created }) })
        return aim
    }

    @Test
    fun `on tick turns on the tick of the action only, and all the way`() {
        val aim = aim(::OnTickAim)
        val goal = AimGoal(Rotation(120f, 30f), 0f, 0f, false, AimGoal.Kind.ENTITY)

        assertTrue(aim.shouldTurn({ it == 0 }, 0))
        assertFalse(aim.shouldTurn({ it == 1 }, 0))
        assertEquals(0, aim.ticksToReach(Rotation.ZERO, goal))

        val step = aim.turn(Rotation.ZERO, goal, true)
        assertEquals(120f, step.deltaYaw)
        assertEquals(30f, step.deltaPitch)
    }

    @Test
    fun `snap starts when the action is due by the time the view is there`() {
        val aim = aim(::SnapAim)

        assertTrue(aim.shouldTurn({ it == 4 }, 4))
        assertFalse(aim.shouldTurn({ it == 4 }, 2))
        assertTrue(aim.shouldTurn({ it == 1 }, 0))
    }

}
