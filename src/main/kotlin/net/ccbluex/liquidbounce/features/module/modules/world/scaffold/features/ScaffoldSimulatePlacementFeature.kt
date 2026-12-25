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
package net.ccbluex.liquidbounce.features.module.modules.world.scaffold.features

import net.ccbluex.liquidbounce.config.types.group.ToggleableValueGroup
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.ModuleScaffold
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.ScaffoldBlockItemSelection.isValidBlock
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.block.SwingMode
import net.ccbluex.liquidbounce.utils.block.doPlacement
import net.ccbluex.liquidbounce.utils.block.targetBlockPos
import net.ccbluex.liquidbounce.utils.clicking.Clicker
import net.ccbluex.liquidbounce.utils.entity.moving
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.InteractionHand
import net.minecraft.world.item.BlockItem
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.item.context.UseOnContext
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.HitResult

internal object ScaffoldSimulatePlacementFeature :
    ToggleableValueGroup(ModuleScaffold, "SimulatePlacementAttempts", false) {

    private val failedAttemptsOnly by boolean("FailedAttemptsOnly", true)

    fun simulate(
        hitResult: BlockHitResult,
        rotation: Rotation,
        clicker: Clicker<*>,
        swingMode: SwingMode,
        onPlaced: (BlockPos) -> Unit,
    ) {
        val suitableHand = InteractionHand.entries.firstOrNull {
            isValidBlock(player.getItemInHand(it))
        } ?: return

        if (shouldSimulate(hitResult, suitableHand) && player.moving && clicker.isClickTick) {
            clicker.click {
                doPlacement(hitResult, rotation, suitableHand, {
                    onPlaced(hitResult.targetBlockPos)
                    true
                }, swingMode = swingMode)
                true
            }
        }
    }

    private fun shouldSimulate(hitResult: BlockHitResult, suitableHand: InteractionHand): Boolean {
        if (!enabled || hitResult.type != HitResult.Type.BLOCK) {
            return false
        }

        val stack = player.getItemInHand(suitableHand)
        val context = UseOnContext(player, suitableHand, hitResult)
        val canPlaceOnFace = (stack.item as BlockItem).getPlacementState(BlockPlaceContext(context)) != null

        return when {
            failedAttemptsOnly -> !canPlaceOnFace
            ModuleScaffold.isUsingSameY -> context.clickedPos.y == ModuleScaffold.placementY &&
                (hitResult.direction != Direction.UP || !canPlaceOnFace)
            else -> {
                val isTargetUnderPlayer = context.clickedPos.y <= player.blockY - 1
                val isTowering = context.clickedPos.y == player.blockY - 1 &&
                    canPlaceOnFace &&
                    context.clickedFace == Direction.UP
                isTargetUnderPlayer && !isTowering
            }
        }
    }

}
