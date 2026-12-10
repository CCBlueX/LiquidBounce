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
package net.ccbluex.liquidbounce.utils.block

import net.ccbluex.liquidbounce.utils.client.player
import net.ccbluex.liquidbounce.utils.client.protocolVersion
import net.ccbluex.liquidbounce.utils.client.usesViaFabricPlus
import net.ccbluex.liquidbounce.utils.client.world
import net.minecraft.core.BlockPos
import net.minecraft.tags.FluidTags
import net.minecraft.world.effect.MobEffectUtil
import net.minecraft.world.effect.MobEffects
import net.minecraft.world.entity.ai.attributes.Attributes
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.block.state.BlockState
import kotlin.math.pow

/**
 * @see net.minecraft.world.level.block.state.BlockBehaviour.getDestroyProgress
 */
fun BlockState.breakProgressPerTick(pos: BlockPos, stack: ItemStack?): Float {
    if (stack == null) {
        return getDestroyProgress(player, world, pos)
    }

    val hardness = getDestroySpeed(world, pos)
    if (hardness == -1f) {
        return 0f
    }

    val multiplier = if (!requiresCorrectToolForDrops() || stack.isCorrectToolForDrops(this)) 30 else 100
    return stack.destroySpeed(this) / hardness / multiplier
}

private fun ItemStack.destroySpeed(state: BlockState): Float {
    var speed = getDestroySpeed(state)

    if (speed > 1f) {
        speed += player.getAttributeValue(Attributes.MINING_EFFICIENCY).toFloat()
    }

    if (MobEffectUtil.hasDigSpeed(player)) {
        speed *= 1f + (MobEffectUtil.getDigSpeedAmplification(player) + 1).toFloat() * 0.2f
    }

    if (player.hasEffect(MobEffects.MINING_FATIGUE)) {
        speed *= fatigueScale(player.getEffect(MobEffects.MINING_FATIGUE)!!.amplifier)
    }

    speed *= player.getAttributeValue(Attributes.BLOCK_BREAK_SPEED).toFloat()
    if (player.isEyeInFluid(FluidTags.WATER)) {
        speed *= player.getAttribute(Attributes.SUBMERGED_MINING_SPEED)!!.value.toFloat()
    }

    if (!player.onGround()) {
        speed /= 5f
    }

    return speed
}

private val isFatigueFixed: Boolean
    get() = !usesViaFabricPlus || protocolVersion.version !in 1 until PROTOCOL_26_3

private fun fatigueScale(amplifier: Int): Float = when {
    isFatigueFixed -> 0.3F.pow(amplifier + 1)
    amplifier == 0 -> 0.3F
    amplifier == 1 -> 0.09F
    amplifier == 2 -> 0.0027F
    else -> 8.1E-4F
}

private const val PROTOCOL_26_3 = 777
