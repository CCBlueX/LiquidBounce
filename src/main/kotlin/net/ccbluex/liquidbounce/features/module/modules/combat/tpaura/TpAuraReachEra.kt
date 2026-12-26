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
package net.ccbluex.liquidbounce.features.module.modules.combat.tpaura

import net.ccbluex.liquidbounce.utils.client.isEqual1_21_4
import net.ccbluex.liquidbounce.utils.client.isNewerThanOrEquals1_21_5
import net.ccbluex.liquidbounce.utils.client.isOlderThan1_20_5
import net.ccbluex.liquidbounce.utils.client.isOlderThanOrEqual1_15_2
import net.ccbluex.liquidbounce.utils.client.player
import net.ccbluex.liquidbounce.utils.client.usesViaFabricPlus
import net.ccbluex.liquidbounce.utils.entity.getEyePositionAt
import net.ccbluex.liquidbounce.utils.raytracing.hasLineOfSight
import net.minecraft.util.Mth
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.ai.attributes.Attributes
import net.minecraft.world.phys.Vec3
import kotlin.math.min

internal const val REACH_MARGIN = 0.1

internal enum class TpAuraReachEra {
    LEGACY_LOS,
    FLAT,
    ATTRIBUTE_ONE,
    ATTRIBUTE_THREE;

    val maxReach: Double
        get() = when (this) {
            LEGACY_LOS, FLAT -> 6.0
            ATTRIBUTE_ONE -> player.getAttributeValue(Attributes.ENTITY_INTERACTION_RANGE) + 1.0
            ATTRIBUTE_THREE -> player.getAttributeValue(Attributes.ENTITY_INTERACTION_RANGE) + 3.0
        }

    fun isInReach(feet: Vec3, target: LivingEntity, throughWallRange: Double?): Boolean {
        val limit = reachTo(feet, target, throughWallRange)
        if (limit <= 0.0) return false
        val eyes = player.getEyePositionAt(feet)
        val distanceSq = when (this) {
            LEGACY_LOS, FLAT -> eyes.distanceToSqr(target.position())
            ATTRIBUTE_ONE, ATTRIBUTE_THREE -> target.boundingBox.distanceToSqr(eyes)
        }
        return distanceSq <= Mth.square(limit)
    }

    private fun reachTo(feet: Vec3, target: LivingEntity, throughWallRange: Double?): Double {
        val blind = if (this == LEGACY_LOS) min(3.0, maxReach) else maxReach
        return when {
            hasLineOfSight(player.getEyePositionAt(feet), target.eyePosition) -> maxReach - REACH_MARGIN
            throughWallRange != null -> min(throughWallRange, blind) - REACH_MARGIN
            else -> 0.0
        }
    }

    companion object {
        fun detect(): TpAuraReachEra = when {
            !usesViaFabricPlus -> ATTRIBUTE_THREE
            !isOlderThan1_20_5 ->
                if (isEqual1_21_4 || isNewerThanOrEquals1_21_5) ATTRIBUTE_THREE else ATTRIBUTE_ONE
            isOlderThanOrEqual1_15_2 -> LEGACY_LOS
            else -> FLAT
        }
    }
}
