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

package net.ccbluex.liquidbounce.utils.aiming.point.features

import net.ccbluex.liquidbounce.config.types.group.ToggleableValueGroup
import net.ccbluex.liquidbounce.config.utils.percentageChance
import net.ccbluex.liquidbounce.event.EventListener
import net.ccbluex.liquidbounce.utils.aiming.point.PointInsideBox
import net.ccbluex.liquidbounce.utils.kotlin.random
import net.ccbluex.liquidbounce.utils.math.equals
import net.minecraft.util.Mth.lerp
import net.minecraft.world.phys.Vec3
import java.util.Random

internal class PointProcessorGaussian(parent: EventListener) :
    ToggleableValueGroup(parent, "Gaussian", false), PointProcessor {

    companion object {

        private const val STDDEV_Z = 0.24453708645460387
        private const val MEAN_X = 0.00942273861037109
        private const val STDDEV_X = 0.23319837528201348
        private const val MEAN_Y = -0.30075078007595923
        private const val STDDEV_Y = 0.3492437109081718
        private const val MEAN_Z = 0.013282929419023442

        private val random = Random()

    }

    private var currentOffset: Vec3 = Vec3.ZERO
    private var targetOffset: Vec3 = Vec3.ZERO

    private val yawFactor by floatRange("YawOffset", 0f..0f, 0.0f..1.0f)
    private val pitchFactor by floatRange("PitchOffset", 0f..0f, 0.0f..1.0f)
    private val chance = percentageChance("Chance", 100f) { random }
    private val speed by floatRange("Speed", 0.1f..0.2f, 0.01f..1f)
    private val tolerance by float("Tolerance", 0.05f, 0.01f..0.1f)

    private fun updateGaussianOffset() {
        val yawScale = yawFactor.random().toDouble()
        val pitchScale = pitchFactor.random().toDouble()

        if (currentOffset.equals(targetOffset, tolerance.toDouble())) {
            if (chance.asBoolean) {
                targetOffset = Vec3(
                    random.nextGaussian(MEAN_X, STDDEV_X) * yawScale,
                    random.nextGaussian(MEAN_Y, STDDEV_Y) * pitchScale,
                    random.nextGaussian(MEAN_Z, STDDEV_Z) * yawScale
                )
            }
        } else {
            currentOffset = Vec3(
                lerp(speed.random().toDouble(), currentOffset.x, targetOffset.x),
                lerp(speed.random().toDouble(), currentOffset.y, targetOffset.y),
                lerp(speed.random().toDouble(), currentOffset.z, targetOffset.z),
            )
        }
    }

    override fun process(point: PointInsideBox, eyes: Vec3): PointInsideBox {
        if ((yawFactor.endInclusive > 0f || pitchFactor.endInclusive > 0f) && chance.isEnabled) {
            updateGaussianOffset()
        }

        return PointInsideBox(point.pos.add(currentOffset), point.box)
    }

}
