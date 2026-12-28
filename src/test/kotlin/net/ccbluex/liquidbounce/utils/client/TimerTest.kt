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
package net.ccbluex.liquidbounce.utils.client

import net.ccbluex.liquidbounce.config.types.group.Mode
import net.ccbluex.liquidbounce.config.types.group.ModeValueGroup
import net.ccbluex.liquidbounce.event.EventListener
import net.ccbluex.liquidbounce.test.MinecraftBootstrap
import net.ccbluex.liquidbounce.utils.kotlin.Priority
import kotlin.test.Test
import kotlin.test.assertEquals

class TimerTest {

    companion object {
        init {
            MinecraftBootstrap.ensureInitialized()
        }
    }

    private class TestGate : EventListener {
        override var running: Boolean = true
    }

    private class TestMode(override val parent: ModeValueGroup<*>) : Mode("Test")

    @Test
    fun `gated speed mode keeps its timer request`() {
        val gate = TestGate()
        val modes = ModeValueGroup(gate, "Modes", { 0 }) { parent -> arrayOf(TestMode(parent)) }
        val mode = modes.activeMode

        Timer.requestTimerSpeed(1.2f, Priority.NORMAL, mode)
        assertEquals(1.2f, Timer.timerSpeed)

        gate.running = false
        assertEquals(1.0f, Timer.timerSpeed)
    }
}
