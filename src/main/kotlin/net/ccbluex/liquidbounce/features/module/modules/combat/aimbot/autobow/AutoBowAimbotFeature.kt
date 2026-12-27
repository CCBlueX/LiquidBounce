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

import net.ccbluex.liquidbounce.config.types.group.ToggleableValueGroup
import net.ccbluex.liquidbounce.event.events.RotationUpdateEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.modules.combat.aimbot.ModuleAutoBow
import net.ccbluex.liquidbounce.utils.aiming.RotationsValueGroup
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.aiming.projectiles.SituationalProjectileAngleCalculator
import net.ccbluex.liquidbounce.utils.client.InteractionTracker
import net.ccbluex.liquidbounce.utils.combat.TargetPriority
import net.ccbluex.liquidbounce.utils.combat.TargetTracker
import net.ccbluex.liquidbounce.utils.entity.PlayerSimulationCache
import net.ccbluex.liquidbounce.utils.entity.getEyePositionAt
import net.ccbluex.liquidbounce.utils.entity.handItems
import net.ccbluex.liquidbounce.utils.entity.usingItemOrNull
import net.ccbluex.liquidbounce.utils.kotlin.Priority
import net.ccbluex.liquidbounce.utils.render.TargetRenderer
import net.ccbluex.liquidbounce.utils.render.trajectory.HeldItemTrajectoryResolver
import net.ccbluex.liquidbounce.utils.render.trajectory.TrajectoryInfo
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.item.BowItem
import net.minecraft.world.item.CrossbowItem
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.TridentItem
import net.minecraft.world.phys.Vec3
import java.util.UUID

private const val SHOOTABLE_TARGET_DISTANCE = 38.0
private const val FAR_OPEN_TARGET_DISTANCE = 45.0

/**
 * Automatically shoots with your bow when you aim correctly at an enemy or when the bow is fully charged.
 */
object AutoBowAimbotFeature : ToggleableValueGroup(ModuleAutoBow, "BowAimbot", true) {

    const val AIM_DELAY = 1

    val targetTracker = TargetTracker(TargetPriority.DISTANCE)
    private val rotations = RotationsValueGroup(this)
    private val throughWalls by boolean("ThroughWalls", true)

    init {
        tree(targetTracker)
        tree(rotations)
        tree(AutoBowPrediction)
        tree(AutoBowAiPrediction)
        tree(TargetRenderer(AutoBowAimbotFeature, targetTracker))
    }

    @Suppress("unused")
    private val rotationHandler = handler<RotationUpdateEvent> {
        val previousTargetId = targetTracker.target?.uuid
        targetTracker.reset()

        // Should check if player is using bow
        val activeStack = player.usingItemOrNull ?: player.handItems.firstOrNull {
            it.item is CrossbowItem && CrossbowItem.isCharged(it)
        }
        val activeItem = activeStack?.item

        if (activeItem !is BowItem && activeItem !is TridentItem && activeItem !is CrossbowItem) {
            return@handler
        }

        val useClearPriority = throughWalls && activeItem is BowItem &&
            (AutoBowPrediction.running || AutoBowAiPrediction.running)
        val rotation = if (useClearPriority) {
            selectBestPredictedTarget(activeStack, previousTargetId)
                ?: selectFallbackBowTarget(activeStack)
        } else {
            targetTracker.select { enemy -> rotationTo(enemy, activeStack, AIM_DELAY) }
        } ?: return@handler

        rotations.rotateTo(rotation, Priority.IMPORTANT_FOR_USAGE_1, considerInventory = true)
    }

    private class TargetChoice(
        val enemy: LivingEntity,
        val dist: Double,
        val candidate: AutoBowAimCandidate,
    )

    private fun selectFallbackBowTarget(activeStack: ItemStack): Rotation? =
        if (AutoBowAiPrediction.running) {
            targetTracker.select { enemy -> rotationTo(enemy, activeStack, AIM_DELAY, AutoBowClearMode.RAW_CLEAR) }
                ?: targetTracker.select { enemy -> rotationTo(enemy, activeStack, AIM_DELAY, AutoBowClearMode.ANY) }
        } else {
            targetTracker.select { enemy -> rotationTo(enemy, activeStack, AIM_DELAY, AutoBowClearMode.ANY) }
        }

    private fun selectBestPredictedTarget(stack: ItemStack, previousTargetId: UUID?): Rotation? {
        val trajectoryInfo = bowTrajectoryInfo(stack, AIM_DELAY) ?: return null
        val eyePos = eyePosAt(AIM_DELAY)
        val sourcePos = eyePos.subtract(0.0, 0.1, 0.0)
        val nearClear = ArrayList<TargetChoice>(4)
        val farClear = ArrayList<TargetChoice>(2)
        for (enemy in targetTracker.targets()) {
            val dist = enemy.distanceTo(player).toDouble()
            val outOfRange = dist > FAR_OPEN_TARGET_DISTANCE ||
                (dist > SHOOTABLE_TARGET_DISTANCE && nearClear.isNotEmpty())
            if (outOfRange) {
                continue
            }
            val candidate = predictedClearCandidate(enemy, trajectoryInfo, eyePos, sourcePos) ?: continue
            if (dist <= SHOOTABLE_TARGET_DISTANCE) {
                nearClear.add(TargetChoice(enemy, dist, candidate))
            } else if (candidate.hitProbability >= 0.64) {
                farClear.add(TargetChoice(enemy, dist, candidate))
            }
        }
        val pool = nearClear.ifEmpty { farClear }.ifEmpty {
            collectRawClearTargets(trajectoryInfo, eyePos, sourcePos)
        }
        val picked = pickTargetChoice(pool, previousTargetId) ?: return null
        targetTracker.target = picked.enemy
        return picked.candidate.rotation
    }

    private fun predictedClearCandidate(
        enemy: LivingEntity,
        trajectoryInfo: TrajectoryInfo,
        eyePos: Vec3,
        sourcePos: Vec3,
    ): AutoBowAimCandidate? {
        if (AutoBowAiPrediction.targetMotion(enemy) != null) {
            return aiAimCandidate(enemy, trajectoryInfo, eyePos, AutoBowClearMode.FULL_CLEAR)
        }
        if (AutoBowPrediction.running && AutoBowPrediction.canPredict(enemy)) {
            return AutoBowPrediction.aimCandidate(
                target = enemy,
                delay = AIM_DELAY,
                trajectoryInfo = trajectoryInfo,
                sourcePos = sourcePos,
                clearMode = AutoBowClearMode.FULL_CLEAR,
            )
        }
        return null
    }

    private fun aiAimCandidate(
        enemy: LivingEntity,
        trajectoryInfo: TrajectoryInfo,
        eyePos: Vec3,
        clearMode: AutoBowClearMode,
    ): AutoBowAimCandidate? {
        val predicted = AutoBowAiPrediction.targetMotion(enemy) ?: return null
        if (predicted.motion.mixture != null) {
            return AutoBowAiPrediction.aimSolution(
                target = enemy,
                trajectoryInfo = trajectoryInfo,
                eyePos = eyePos,
                delay = AIM_DELAY,
                clearMode = clearMode,
            )?.let { AutoBowAimCandidate(it.rotation, it.hitProbability) }
        }
        val calculator = if (clearMode == AutoBowClearMode.ANY) {
            SituationalProjectileAngleCalculator
        } else {
            SituationalProjectileAngleCalculator.VerifyHitResult(enemy)
        }
        return calculator.calculateAngleFor(
            trajectoryInfo,
            sourcePos = eyePos,
            targetPosFunction = AutoBowAiPrediction.motion(enemy, AIM_DELAY),
            targetShape = enemy.dimensions,
        )?.let { AutoBowAimCandidate(it, 1.0) }
    }

    private fun collectRawClearTargets(
        trajectoryInfo: TrajectoryInfo,
        eyePos: Vec3,
        sourcePos: Vec3,
    ): List<TargetChoice> {
        if (!AutoBowPrediction.running && !AutoBowAiPrediction.running) {
            return emptyList()
        }
        val rawClear = ArrayList<TargetChoice>(2)
        for (enemy in targetTracker.targets()) {
            val dist = enemy.distanceTo(player).toDouble()
            if (dist > SHOOTABLE_TARGET_DISTANCE) {
                continue
            }
            val candidate = when {
                AutoBowAiPrediction.targetMotion(enemy) != null ->
                    aiAimCandidate(enemy, trajectoryInfo, eyePos, AutoBowClearMode.RAW_CLEAR)
                AutoBowPrediction.running && AutoBowPrediction.canPredict(enemy) ->
                    AutoBowPrediction.aimCandidate(
                        target = enemy,
                        delay = AIM_DELAY,
                        trajectoryInfo = trajectoryInfo,
                        sourcePos = sourcePos,
                        clearMode = AutoBowClearMode.RAW_CLEAR,
                    )
                else -> null
            } ?: continue
            rawClear.add(TargetChoice(enemy, dist, candidate))
        }
        return rawClear
    }

    private fun pickTargetChoice(
        candidates: List<TargetChoice>,
        previousTargetId: UUID?,
    ): TargetChoice? {
        if (candidates.isEmpty()) {
            return null
        }
        val nearlyCharged = player.ticksUsingItem >= AutoBowAutoShootFeature.minReleaseChargeTicks - 2
        if (nearlyCharged && previousTargetId != null) {
            val closestDist = candidates.first().dist
            candidates.firstOrNull {
                it.enemy.uuid == previousTargetId && it.dist <= closestDist + 6.0
            }?.let { return it }
        }
        return candidates.first()
    }

    fun rotationTo(enemy: LivingEntity, stack: ItemStack, delay: Int): Rotation? =
        rotationTo(enemy, stack, delay, AutoBowClearMode.ANY)

    internal fun bowTrajectoryInfo(stack: ItemStack, delay: Int): TrajectoryInfo? = when (stack.item) {
        is BowItem -> {
            val trackerTicks = InteractionTracker.ticksUsingItem
            val trackerLead = (trackerTicks - player.ticksUsingItem).coerceIn(0, 2)
            val baseTicks = trackerTicks + delay
            val useTicks = if (delay > 0 && AutoBowAutoShootFeature.enabled) {
                maxOf(baseTicks, AutoBowAutoShootFeature.minReleaseChargeTicks + trackerLead)
            } else {
                baseTicks
            }
            TrajectoryInfo.bowWithUsageDuration(useTicks)
        }
        else -> HeldItemTrajectoryResolver.resolveHeldItemPrimaryShot(player, stack, true)?.trajectoryInfo
    }

    private fun eyePosAt(delay: Int): Vec3 {
        val ownPos = PlayerSimulationCache.extrapolate(player, delay).getPositionInTicks(0.0)
        return player.getEyePositionAt(ownPos)
    }

    private fun aiRotationTo(
        enemy: LivingEntity,
        trajectoryInfo: TrajectoryInfo,
        eyePos: Vec3,
        delay: Int,
        clearMode: AutoBowClearMode,
    ): Rotation? {
        val predicted = AutoBowAiPrediction.targetMotion(enemy) ?: return null
        if (predicted.motion.mixture != null) {
            return AutoBowAiPrediction.aimSolution(
                target = enemy,
                trajectoryInfo = trajectoryInfo,
                eyePos = eyePos,
                delay = delay,
                clearMode = clearMode,
            )?.rotation
        }
        val calculator = if (clearMode == AutoBowClearMode.ANY) {
            SituationalProjectileAngleCalculator
        } else {
            SituationalProjectileAngleCalculator.VerifyHitResult(enemy)
        }
        return calculator.calculateAngleFor(
            trajectoryInfo,
            sourcePos = eyePos,
            targetPosFunction = AutoBowAiPrediction.motion(enemy, delay),
            targetShape = enemy.dimensions,
        )
    }

    private fun rotationTo(
        enemy: LivingEntity,
        stack: ItemStack,
        delay: Int,
        clearMode: AutoBowClearMode,
    ): Rotation? {
        val trajectoryInfo = bowTrajectoryInfo(stack, delay) ?: return null
        val eyePos = eyePosAt(delay)

        if (stack.item is BowItem && AutoBowAiPrediction.targetMotion(enemy) != null) {
            val mode = if (throughWalls) clearMode else AutoBowClearMode.RAW_CLEAR
            return aiRotationTo(enemy, trajectoryInfo, eyePos, delay, mode)
        }

        if (stack.item is BowItem && AutoBowPrediction.running && AutoBowPrediction.canPredict(enemy)) {
            val mode = if (throughWalls) clearMode else AutoBowClearMode.RAW_CLEAR
            return AutoBowPrediction.aimRotation(
                target = enemy,
                delay = delay,
                trajectoryInfo = trajectoryInfo,
                sourcePos = eyePos.subtract(0.0, 0.1, 0.0),
                clearMode = mode,
            )
        }

        val allowThroughWalls = throughWalls && clearMode == AutoBowClearMode.ANY
        val calculator = if (allowThroughWalls) {
            SituationalProjectileAngleCalculator
        } else {
            SituationalProjectileAngleCalculator.VerifyHitResult(enemy)
        }
        val motion = AutoBowPrediction.motion(enemy, delay)
        return calculator.calculateAngleFor(
            trajectoryInfo,
            sourcePos = eyePos,
            targetPosFunction = { ticks -> motion.getPositionInTicks(ticks + 0.5) },
            targetShape = enemy.dimensions
        )
    }

}
