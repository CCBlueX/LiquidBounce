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

import net.ccbluex.agent.simulation.PositionExtrapolation
import net.ccbluex.agent.skills.shoot.Archer
import net.ccbluex.agent.skills.shoot.Clearance
import net.ccbluex.agent.v26_3.toAgent
import net.ccbluex.agent.v26_3.toMinecraft
import net.ccbluex.liquidbounce.config.types.group.ToggleableValueGroup
import net.ccbluex.liquidbounce.event.events.RotationUpdateEvent
import net.ccbluex.liquidbounce.event.events.WorldChangeEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.modules.combat.aimbot.ModuleAutoBow
import net.ccbluex.liquidbounce.utils.aiming.RotationsValueGroup
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.aiming.projectiles.SituationalProjectileAngleCalculator
import net.ccbluex.liquidbounce.utils.client.InteractionTracker
import net.ccbluex.liquidbounce.utils.combat.TargetPriority
import net.ccbluex.liquidbounce.utils.combat.TargetTracker
import net.ccbluex.liquidbounce.utils.entity.handItems
import net.ccbluex.liquidbounce.utils.entity.usingItemOrNull
import net.ccbluex.liquidbounce.utils.kotlin.EventPriorityConvention
import net.ccbluex.liquidbounce.utils.kotlin.Priority
import net.ccbluex.liquidbounce.utils.navigation.LocalPlayerBody
import net.ccbluex.liquidbounce.utils.render.TargetRenderer
import net.ccbluex.liquidbounce.utils.render.trajectory.HeldItemTrajectoryResolver
import net.ccbluex.liquidbounce.utils.render.trajectory.TrajectoryInfo
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.BowItem
import net.minecraft.world.item.CrossbowItem
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.TridentItem
import java.util.UUID

private const val SHOOTABLE_TARGET_DISTANCE = 38.0
private const val FAR_OPEN_TARGET_DISTANCE = 45.0

/**
 * Automatically shoots with your bow when you aim correctly at an enemy or when the bow is fully charged.
 */
object AutoBowAimbotFeature : ToggleableValueGroup(ModuleAutoBow, "BowAimbot", true) {

    const val AIM_DELAY = 1

    val targetTracker = TargetTracker(TargetPriority.DISTANCE)
    private val body = LocalPlayerBody(this)
    internal val archer = Archer(body)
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
    private val archerHandler = handler<RotationUpdateEvent>(priority = EventPriorityConvention.FIRST_PRIORITY) {
        when {
            AutoBowPrediction.running -> archer.tick()
            AutoBowAiPrediction.running -> archer.tick(emptyList())
            else -> archer.clear()
        }
    }

    @Suppress("unused")
    private val worldChangeHandler = handler<WorldChangeEvent> {
        archer.clear()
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

    private class PredictedAim(val rotation: Rotation, val hitChance: Double)

    private class TargetChoice(val enemy: LivingEntity, val dist: Double, val aim: PredictedAim)

    private fun selectFallbackBowTarget(activeStack: ItemStack): Rotation? =
        if (AutoBowAiPrediction.running) {
            targetTracker.select { enemy -> rotationTo(enemy, activeStack, AIM_DELAY, Clearance.CLEAR) }
                ?: targetTracker.select { enemy -> rotationTo(enemy, activeStack, AIM_DELAY, Clearance.ANY) }
        } else {
            targetTracker.select { enemy -> rotationTo(enemy, activeStack, AIM_DELAY, Clearance.ANY) }
        }

    private fun selectBestPredictedTarget(stack: ItemStack, previousTargetId: UUID?): Rotation? {
        val near = ArrayList<TargetChoice>(4)
        val far = ArrayList<TargetChoice>(2)
        for (enemy in targetTracker.targets()) {
            val dist = enemy.distanceTo(player).toDouble()
            if (dist > FAR_OPEN_TARGET_DISTANCE || dist > SHOOTABLE_TARGET_DISTANCE && near.isNotEmpty()) {
                continue
            }
            val aim = predictedAim(enemy, stack, AIM_DELAY, Clearance.WIDE) ?: continue
            if (dist <= SHOOTABLE_TARGET_DISTANCE) {
                near.add(TargetChoice(enemy, dist, aim))
            } else if (aim.hitChance >= 0.64) {
                far.add(TargetChoice(enemy, dist, aim))
            }
        }
        val pool = near.ifEmpty { far }.ifEmpty { clearTargets(stack) }
        val picked = pickTargetChoice(pool, previousTargetId) ?: return null
        targetTracker.target = picked.enemy
        return picked.aim.rotation
    }

    private fun clearTargets(stack: ItemStack): List<TargetChoice> = targetTracker.targets().mapNotNull { enemy ->
        val dist = enemy.distanceTo(player).toDouble()
        if (dist > SHOOTABLE_TARGET_DISTANCE) {
            return@mapNotNull null
        }
        predictedAim(enemy, stack, AIM_DELAY, Clearance.CLEAR)?.let { TargetChoice(enemy, dist, it) }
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
        rotationTo(enemy, stack, delay, Clearance.ANY)

    private fun rotationTo(enemy: LivingEntity, stack: ItemStack, delay: Int, clearance: Clearance): Rotation? {
        val allowed = if (throughWalls) clearance else Clearance.CLEAR
        val isPredicted = AutoBowAiPrediction.targetMotion(enemy) != null || AutoBowPrediction.canPredict(enemy)
        if (stack.item is BowItem && isPredicted) {
            return predictedAim(enemy, stack, delay, allowed)?.rotation
        }
        val motion = AutoBowPrediction.motion(enemy, delay)
        return calculatedRotation(enemy, stack, delay, allowed) { ticks -> motion.getPositionInTicks(ticks + 0.5) }
    }

    private fun predictedAim(enemy: LivingEntity, stack: ItemStack, delay: Int, clearance: Clearance): PredictedAim? {
        val mixture = AutoBowAiPrediction.mixture(enemy)
        if (mixture == null && AutoBowAiPrediction.targetMotion(enemy) != null) {
            return calculatedRotation(enemy, stack, delay, clearance, motion = AutoBowAiPrediction.motion(enemy, delay))
                ?.let { PredictedAim(it, 1.0) }
        }
        if (enemy !is Player) {
            return null
        }
        return archer.aimAt(
            target = enemy.toAgent(),
            drawTicks = drawTicks(delay),
            clearance = clearance,
            delay = delay,
            mixture = mixture,
        )?.let { PredictedAim(Rotation(it.rotation.yRot, it.rotation.xRot), it.hitChance) }
    }

    private fun calculatedRotation(
        enemy: LivingEntity,
        stack: ItemStack,
        delay: Int,
        clearance: Clearance,
        motion: PositionExtrapolation,
    ): Rotation? {
        val calculator = if (clearance == Clearance.ANY) {
            SituationalProjectileAngleCalculator
        } else {
            SituationalProjectileAngleCalculator.VerifyHitResult(enemy)
        }
        return calculator.calculateAngleFor(
            trajectoryInfo(stack, delay) ?: return null,
            sourcePos = body.eyePositionInTicks(delay).toMinecraft(),
            targetPosFunction = motion,
            targetShape = enemy.dimensions,
        )
    }

    private fun trajectoryInfo(stack: ItemStack, delay: Int): TrajectoryInfo? = if (stack.item is BowItem) {
        TrajectoryInfo.bowWithUsageDuration(drawTicks(delay))
    } else {
        HeldItemTrajectoryResolver.resolveHeldItemPrimaryShot(player, stack, true)?.trajectoryInfo
    }

    internal fun drawTicks(delay: Int): Int {
        val drawTicks = InteractionTracker.ticksUsingItem + delay
        if (delay == 0 || !AutoBowAutoShootFeature.enabled) {
            return drawTicks
        }
        val lead = (InteractionTracker.ticksUsingItem - player.ticksUsingItem).coerceIn(0, 2)
        return maxOf(drawTicks, AutoBowAutoShootFeature.minReleaseChargeTicks + lead)
    }

    override fun onDisabled() {
        archer.clear()
    }

}
