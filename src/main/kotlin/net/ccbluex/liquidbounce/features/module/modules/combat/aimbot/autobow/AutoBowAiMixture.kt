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

package net.ccbluex.liquidbounce.features.module.modules.combat.aimbot.autobow

import net.ccbluex.agent.math.Vec3
import net.ccbluex.agent.prediction.Mixture
import net.ccbluex.agent.v26_3.toAgent
import net.ccbluex.liquidbounce.deeplearn.motion.MotionMixture
import net.ccbluex.liquidbounce.deeplearn.motion.PredictedMotion

internal class AutoBowAiMixture(
    private val motion: PredictedMotion,
    private val mixture: MotionMixture,
    override val origin: Vec3,
    override val age: Int,
    override val staleTicks: Int,
) : Mixture {

    override val modeCount: Int
        get() = mixture.modes

    override fun weight(mode: Int): Double = mixture.weight(mode)

    override fun offsetAt(mode: Int, ticks: Double): Vec3 = mixture.offsetAt(mode, ticks).toAgent()

    override fun deviationAt(mode: Int, ticks: Double): Vec3 = mixture.deviationAt(mode, ticks).toAgent()

    override fun correlationAt(mode: Int, ticks: Double): Double = mixture.correlationAt(mode, ticks)

    override fun offsetAt(ticks: Double): Vec3 = motion.offsetAt(ticks).toAgent()
}
