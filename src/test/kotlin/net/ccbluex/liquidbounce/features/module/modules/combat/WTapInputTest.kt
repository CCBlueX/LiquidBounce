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
package net.ccbluex.liquidbounce.features.module.modules.combat

import net.ccbluex.liquidbounce.utils.movement.DirectionalInput
import kotlin.test.Test
import kotlin.test.assertEquals

class WTapInputTest {

    @Test
    fun `movement cancellation removes only forward and backward input`() {
        for (forwards in listOf(false, true)) {
            for (backwards in listOf(false, true)) {
                for (left in listOf(false, true)) {
                    for (right in listOf(false, true)) {
                        val input = DirectionalInput(forwards, backwards, left, right)

                        assertEquals(DirectionalInput(false, false, left, right), input.withoutLongitudinalMovement())
                    }
                }
            }
        }
    }

    @Test
    fun `strafing remains active when forward movement is cancelled`() {
        assertEquals(DirectionalInput.LEFT, DirectionalInput.FORWARDS_LEFT.withoutLongitudinalMovement())
        assertEquals(DirectionalInput.RIGHT, DirectionalInput.BACKWARDS_RIGHT.withoutLongitudinalMovement())
    }

    @Test
    fun `pure forward and backward input is cancelled`() {
        assertEquals(DirectionalInput.NONE, DirectionalInput.FORWARDS.withoutLongitudinalMovement())
        assertEquals(DirectionalInput.NONE, DirectionalInput.BACKWARDS.withoutLongitudinalMovement())
    }

}
