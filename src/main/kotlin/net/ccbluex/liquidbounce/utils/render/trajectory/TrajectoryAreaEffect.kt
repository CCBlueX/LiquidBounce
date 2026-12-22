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

package net.ccbluex.liquidbounce.utils.render.trajectory

import net.minecraft.core.component.DataComponentGetter
import net.minecraft.core.component.DataComponents
import net.minecraft.world.entity.projectile.throwableitemprojectile.AbstractThrownPotion

@JvmRecord
data class TrajectoryAreaEffect(
    val radius: Float,
    val targetFilter: TargetFilter = TargetFilter.NONE,
    val isKnockbackOnly: Boolean = false,
) {
    enum class TargetFilter {
        NONE,
        LIVING_ENTITIES,
        POTION_AFFECTED,
    }

    companion object {
        @JvmField
        val SPLASH_POTION = TrajectoryAreaEffect(
            AbstractThrownPotion.SPLASH_RANGE.toFloat(),
            TargetFilter.POTION_AFFECTED,
        )

        @JvmField
        val LINGERING_POTION = TrajectoryAreaEffect(3.0F)

        @JvmField
        val FIREWORK_ROCKET = TrajectoryAreaEffect(5.0F, TargetFilter.LIVING_ENTITIES)

        @JvmField
        val LARGE_FIREBALL = TrajectoryAreaEffect(2.0F, TargetFilter.LIVING_ENTITIES)

        @JvmField
        val DRAGON_FIREBALL = TrajectoryAreaEffect(3.0F)

        @JvmField
        val WITHER_SKULL = TrajectoryAreaEffect(2.0F, TargetFilter.LIVING_ENTITIES)

        @JvmField
        val WIND_CHARGE = TrajectoryAreaEffect(2.4F, isKnockbackOnly = true)

        @JvmField
        val BREEZE_WIND_CHARGE = TrajectoryAreaEffect(6.0F, isKnockbackOnly = true)

        @JvmStatic
        fun potion(isLingering: Boolean): TrajectoryAreaEffect =
            if (isLingering) LINGERING_POTION else SPLASH_POTION

        @JvmStatic
        fun firework(item: DataComponentGetter): TrajectoryAreaEffect? {
            val fireworks = item[DataComponents.FIREWORKS] ?: return null
            return if (fireworks.explosions.isNotEmpty()) FIREWORK_ROCKET else null
        }
    }
}
