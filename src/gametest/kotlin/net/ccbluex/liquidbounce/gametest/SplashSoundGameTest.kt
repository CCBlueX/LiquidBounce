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

import net.ccbluex.gametest.harness.ClientGameTest

private const val MAX_WAIT_TICKS = 100

private fun openClipLines() = Thread.getAllStackTraces().keys.filter { it.isAlive && it.name == "Direct Clip" }

class SplashSoundGameTest : ClientGameTest({ context ->
    var open = openClipLines()
    var waited = 0
    while (open.isNotEmpty() && waited++ < MAX_WAIT_TICKS) {
        context.waitTicks(1)
        open = openClipLines()
    }
    check(open.isEmpty()) { "The splash left ${open.size} Java Sound clip lines open" }
})
