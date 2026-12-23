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

package net.ccbluex.liquidbounce.deeplearn.motion

import net.ccbluex.liquidbounce.injection.mixins.minecraft.entity.MixinColorParticleOptionAccessor
import net.ccbluex.liquidbounce.utils.aiming.RotationManager
import net.ccbluex.liquidbounce.utils.client.mc
import net.ccbluex.liquidbounce.utils.client.network
import net.ccbluex.liquidbounce.utils.entity.armorItems
import net.ccbluex.liquidbounce.utils.entity.serverPosition
import net.ccbluex.liquidbounce.utils.item.armorValue
import net.minecraft.core.BlockPos
import net.minecraft.core.Holder
import net.minecraft.core.particles.ColorParticleOption
import net.minecraft.util.ARGB
import net.minecraft.util.Mth
import net.minecraft.world.damagesource.CombatRules
import net.minecraft.world.effect.MobEffect
import net.minecraft.world.effect.MobEffects
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.Items
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.GameType
import kotlin.math.abs

internal class TrackedPlayer(val player: Player) {

    private val isLocal = player === mc.player
    private val pos get() = if (isLocal) player.position() else player.serverPosition
    private val spawnPos = pos
    private val armor
        get() = (player.armorItems.sumOf { it.armorValue } / CombatRules.MAX_ARMOR).toFloat().coerceIn(0.0f, 1.0f)
    private val mainHand get() = HeldItemClass.of(player.mainHandItem)
    private val offHand get() = HeldItemClass.of(player.offhandItem)

    private var isGhost = false
    private var hoverTicks = 0
    private var hoverY = 0.0
    private var swing = player.currentSwing

    fun update(level: BlockGetter) {
        if (!player.isInvisible) {
            isGhost = false
            hoverTicks = 0
            return
        }

        if (PlayerFlag.ON_GROUND.isSet() || isInLiquidOrClimbable(level)) {
            hoverTicks = 0
        } else if (hoverTicks++ == 0) {
            hoverY = pos.y
        }

        isGhost = isGhost || hoverTicks >= 15 && pos.y - hoverY > -2.5 || when (player.mainHandItem.item) {
            Items.COMPASS, Items.RECOVERY_COMPASS, Items.CLOCK,
            Items.COMPARATOR, Items.PAPER, Items.WRITTEN_BOOK -> true
            else -> false
        }
    }

    fun isPlaying(): Boolean {
        val info = network.getPlayerInfo(player.uuid)
        return when {
            player.uuid.version() == 2 || info?.gameMode == GameType.SPECTATOR -> false
            isLocal -> !player.abilities.mayfly && !player.abilities.flying
            info == null || isGhost -> false
            else -> !player.isInvisible || armor > 0.0f ||
                mainHand != HeldItemClass.NONE || offHand != HeldItemClass.NONE
        }
    }

    fun hasNewSwing(): Boolean {
        val previous = swing
        swing = player.currentSwing
        return isLocal && swing != null && swing !== previous
    }

    fun toTick(): PlayerTick {
        val yRot = when {
            isLocal -> RotationManager.serverRotation.yRot
            player.lerpHeadSteps > 0 -> player.lerpYHeadRot.toFloat()
            else -> player.yHeadRot
        }

        return PlayerTick(
            id = player.uuid,
            pos = pos,
            yRot = Mth.wrapDegrees(yRot),
            xRot = if (isLocal) {
                RotationManager.serverRotation.xRot
            } else {
                player.interpolation.target()?.xRot() ?: player.xRot
            },
            swing = 0.0f,
            hurt = player.hurtTime / 10.0f,
            armor = armor,
            flags = PlayerFlag.entries.sumOf { if (it.isSet()) it.bit else 0 },
            mainHand = mainHand,
            offHand = offHand,
        )
    }

    private fun PlayerFlag.isSet() = when (this) {
        PlayerFlag.ON_GROUND -> player.onGround() || pos == spawnPos
        PlayerFlag.SNEAKING -> player.isShiftKeyDown
        PlayerFlag.SPRINTING -> player.isSprinting
        PlayerFlag.USING_ITEM -> player.isUsingItem
        PlayerFlag.SWINGING, PlayerFlag.PLACING_BLOCK -> false
        PlayerFlag.HURT -> player.hurtTime == 10
        PlayerFlag.LOCAL -> isLocal
        PlayerFlag.SPEED -> hasVisible(MobEffects.SPEED)
        PlayerFlag.SLOWNESS -> hasVisible(MobEffects.SLOWNESS)
        PlayerFlag.JUMP_BOOST -> hasVisible(MobEffects.JUMP_BOOST)
    }

    private fun hasVisible(effect: Holder<MobEffect>) = isLocal && player.hasEffect(effect) ||
        player.entityData.get(LivingEntity.DATA_EFFECT_PARTICLES)
            .any { it is ColorParticleOption && it.argb.isCloseTo(effect.value().color) }

    private fun isInLiquidOrClimbable(level: BlockGetter) = (0..1).any {
        val state = level.getBlockState(BlockPos.containing(pos).above(it))
        val type = BlockClass.of(state)
        !state.fluidState.isEmpty || type == BlockClass.CLIMBABLE || type == BlockClass.COBWEB
    }
}

private val ColorParticleOption.argb get() = (this as MixinColorParticleOptionAccessor).color

private fun Int.isCloseTo(color: Int) = abs(ARGB.red(this) - ARGB.red(color)) <= 12 &&
    abs(ARGB.green(this) - ARGB.green(color)) <= 12 &&
    abs(ARGB.blue(this) - ARGB.blue(color)) <= 12
