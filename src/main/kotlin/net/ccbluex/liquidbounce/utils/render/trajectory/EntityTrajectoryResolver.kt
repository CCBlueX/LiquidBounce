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

import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.projectile.FireworkRocketEntity
import net.minecraft.world.entity.projectile.FishingHook
import net.minecraft.world.entity.projectile.arrow.AbstractArrow
import net.minecraft.world.entity.projectile.arrow.ThrownTrident
import net.minecraft.world.entity.projectile.hurtingprojectile.DragonFireball
import net.minecraft.world.entity.projectile.hurtingprojectile.Fireball
import net.minecraft.world.entity.projectile.hurtingprojectile.LargeFireball
import net.minecraft.world.entity.projectile.hurtingprojectile.WitherSkull
import net.minecraft.world.entity.projectile.hurtingprojectile.windcharge.AbstractWindCharge
import net.minecraft.world.entity.projectile.hurtingprojectile.windcharge.BreezeWindCharge
import net.minecraft.world.entity.projectile.throwableitemprojectile.AbstractThrownPotion
import net.minecraft.world.entity.projectile.throwableitemprojectile.Snowball
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEgg
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownExperienceBottle
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownLingeringPotion

object EntityTrajectoryResolver {
    @JvmStatic
    fun resolveEntityTrajectory(
        entity: Entity,
        activeArrows: Boolean,
        activeOthers: Boolean,
    ): TrajectoryDescriptor? {
        if (activeArrows && entity is AbstractArrow && entity !is ThrownTrident && !entity.isInGround) {
            return TrajectoryDescriptor.ENTITY_ARROW
        }
        if (!activeOthers) {
            return null
        }

        return when (entity) {
            is AbstractThrownPotion -> TrajectoryDescriptor.POTION
            is ThrownTrident -> {
                if (!entity.isInGround) {
                    TrajectoryDescriptor.TRIDENT
                } else {
                    null
                }
            }
            is ThrownEnderpearl -> TrajectoryDescriptor.ENDER_PEARL
            is Snowball -> TrajectoryDescriptor.SNOWBALL
            is ThrownExperienceBottle -> TrajectoryDescriptor.EXP_BOTTLE
            is ThrownEgg -> TrajectoryDescriptor.EGG
            is FishingHook -> if (entity.hookedIn != null) null else TrajectoryDescriptor.FISHING_BOBBER
            is FireworkRocketEntity -> TrajectoryDescriptor.FIREWORK_ROCKET
            is Fireball -> TrajectoryDescriptor.FIREBALL
            is DragonFireball -> TrajectoryDescriptor.DRAGON_FIREBALL
            is WitherSkull -> TrajectoryDescriptor.WITHER_SKULL
            is AbstractWindCharge -> TrajectoryDescriptor.WIND_CHARGE
            else -> null
        }
    }

    @JvmStatic
    fun resolveEntityAreaEffect(entity: Entity): TrajectoryAreaEffect? = when (entity) {
        is AbstractThrownPotion -> TrajectoryAreaEffect.potion(entity is ThrownLingeringPotion)
        is FireworkRocketEntity -> TrajectoryAreaEffect.firework(entity.item)
        is LargeFireball -> TrajectoryAreaEffect.LARGE_FIREBALL
        is DragonFireball -> TrajectoryAreaEffect.DRAGON_FIREBALL
        is WitherSkull -> TrajectoryAreaEffect.WITHER_SKULL
        is BreezeWindCharge -> TrajectoryAreaEffect.BREEZE_WIND_CHARGE
        is AbstractWindCharge -> TrajectoryAreaEffect.WIND_CHARGE
        else -> null
    }
}
