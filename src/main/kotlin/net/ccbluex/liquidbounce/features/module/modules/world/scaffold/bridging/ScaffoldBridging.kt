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
package net.ccbluex.liquidbounce.features.module.modules.world.scaffold.bridging

import net.ccbluex.liquidbounce.config.types.group.Mode
import net.ccbluex.liquidbounce.config.types.group.ModeValueGroup
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.ModuleScaffold
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.ModuleScaffold.bridging
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.features.ScaffoldLedgeFeature
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.aiming.utils.RotationUtil.angleDifference
import net.ccbluex.liquidbounce.utils.entity.getMovementDirectionOfInput
import net.ccbluex.liquidbounce.utils.math.geometry.Line
import net.ccbluex.liquidbounce.utils.movement.DirectionalInput
import kotlin.math.abs
import kotlin.math.round

sealed class ScaffoldBridging(
    name: String,
    aliases: List<String> = emptyList(),
    walksOverEdges: Boolean = false,
) : Mode(name, aliases) {

    final override val parent: ModeValueGroup<*>
        get() = bridging

    internal val ledge = if (walksOverEdges) tree(ScaffoldLedgeFeature(this)) else null

    override fun disable() {
        ledge?.reset()
        super.disable()
    }

    open val shouldHoldLook: Boolean
        get() = false

    open val tolerance: Float
        get() = 0f

    open fun look(): Rotation? = null

    open fun wantedLine(row: Line): Line = row

    protected fun movement(): Float? {
        val input = ModuleScaffold.rawInput
        if (input != DirectionalInput.NONE) {
            val movement = player.getMovementDirectionOfInput(input)
            val held = step
            if (held == null || abs(angleDifference(movement, held)) > 45f / 2 + 10f) {
                step = round(movement / 45f) * 45f
            }
        }
        return step
    }

    companion object {

        private var step: Float? = null

        fun reset() {
            step = null
            ScaffoldBridgingGodBridge.reset()
        }

    }

}
