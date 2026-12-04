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
package net.ccbluex.liquidbounce.features.module.modules.combat.interceptelytra

import net.ccbluex.liquidbounce.config.types.list.Tagged
import net.ccbluex.liquidbounce.event.events.GameTickEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.utils.aiming.RotationManager
import net.ccbluex.liquidbounce.utils.aiming.RotationsValueGroup
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.client.Chronometer
import net.ccbluex.liquidbounce.utils.client.mc
import net.ccbluex.liquidbounce.utils.client.player
import net.ccbluex.liquidbounce.utils.client.world
import net.ccbluex.liquidbounce.utils.entity.PlayerSimulationCache
import net.ccbluex.liquidbounce.utils.entity.lastPos
import net.ccbluex.liquidbounce.utils.entity.ping
import net.ccbluex.liquidbounce.utils.entity.squaredBoxedDistanceTo
import net.ccbluex.liquidbounce.utils.inventory.InventoryManager
import net.ccbluex.liquidbounce.utils.inventory.Slots
import net.ccbluex.liquidbounce.utils.inventory.useHotbarSlotOrOffhand
import net.ccbluex.liquidbounce.utils.combat.shouldBeAttacked
import net.ccbluex.liquidbounce.utils.kotlin.Priority
import net.ccbluex.liquidbounce.utils.kotlin.random
import net.ccbluex.liquidbounce.utils.math.sq
import net.ccbluex.liquidbounce.utils.render.trajectory.TrajectoryInfo
import net.ccbluex.liquidbounce.utils.render.trajectory.TrajectoryInfoRenderer
import net.ccbluex.liquidbounce.utils.render.trajectory.TrajectoryType
import net.minecraft.SharedConstants
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.Items
import net.minecraft.world.phys.Vec3

object ModuleInterceptElytra : ClientModule("InterceptElytra", ModuleCategories.COMBAT) {
    private val range by float("Range", 32f, 10f..64f, "blocks")
    private val requireGliding by boolean("RequireGliding", true)
    private val minimumTargetSpeed by float("MinimumTargetSpeed", 0.2f, 0f..5f, "blocks/tick")
    private val aimMode by enumChoice("AimMode", AimMode.INTERCEPT_POINT)
    private val predictionMode by enumChoice("PredictionMode", PredictionMode.LINEAR)
    private val predictionMultiplier by floatRange("PredictionMultiplier", 1.8f..2.0f, 0.5f..3f)
    private val maxFlightTicks by int("MaxFlightTicks", 30, 10..60, "ticks")
    private val cooldown by intRange("Cooldown", 10..12, 10..50, "ticks")
    private val slotResetDelay by intRange("SlotResetDelay", 0..0, 0..20, "ticks")
    private val aimOffThreshold by float("AimOffThreshold", 2f, 0.5f..10f, "°")
    private val considerInventory by boolean("ConsiderInventory", true)
    private val lagCompensation by boolean("LagCompensation", true)
    private val requireLineOfSight by boolean("RequireLineOfSight", true)
    private val verifyHit by boolean("VerifyHit", false)
    private val rotations = tree(RotationsValueGroup(this))

    private val chronometer = Chronometer()

    private var engagedTarget: LivingEntity? = null
    private var engagedMultiplier: Float = 1.0f

    private val cooldownReached: Boolean
        get() = chronometer.hasElapsed((cooldown.random() * SharedConstants.MILLIS_PER_TICK).toLong())

    @Suppress("unused")
    private val interceptHandler = handler<GameTickEvent> {
        if (player.isUsingItem || (considerInventory && InventoryManager.isInventoryOpen)) {
            return@handler
        }

        val target = selectBestGlider() ?: run {
            engagedTarget = null
            return@handler
        }

        if (target !== engagedTarget) {
            engagedTarget = target
            engagedMultiplier = predictionMultiplier.random()
        }

        val slot = Slots.OffhandWithHotbar.findSlot(Items.WIND_CHARGE) ?: return@handler

        val aim = calculateAim(target)

        if (verifyHit && !passesVerification(aim)) {
            return@handler
        }

        RotationManager.setRotationTarget(
            rotations.toRotationTarget(aim.rotation, considerInventory = considerInventory),
            Priority.IMPORTANT_FOR_USAGE_2,
            this@ModuleInterceptElytra,
        )

        if (RotationManager.serverRotation.directionAngleTo(aim.rotation) <= aimOffThreshold && cooldownReached) {
            useHotbarSlotOrOffhand(slot, slotResetDelay.random(), aim.rotation.yaw, aim.rotation.pitch)
            chronometer.reset()
        }
    }

    override fun onEnabled() {
        chronometer.reset()
    }

    override fun onDisabled() {
        engagedTarget = null
        engagedMultiplier = 1.0f
    }

    private fun selectBestGlider(): LivingEntity? {
        var bestTarget: LivingEntity? = null
        var bestDistanceSq = Double.POSITIVE_INFINITY

        for (entity in world.entitiesForRendering()) {
            val glider = asTargetableGlider(entity) ?: continue

            val distanceSq = glider.squaredBoxedDistanceTo(player)
            if (distanceSq <= range.sq() && distanceSq < bestDistanceSq && hasLineOfSight(glider)) {
                bestDistanceSq = distanceSq
                bestTarget = glider
            }
        }

        return bestTarget
    }

    private fun asTargetableGlider(entity: Entity): LivingEntity? {
        val glider = entity as? Player ?: return null
        val hasSpeed = glider.deltaMovement.horizontalDistance() >= minimumTargetSpeed

        return glider.takeIf { candidate ->
            candidate !== player &&
                candidate.isAlive &&
                !candidate.isSpectator &&
                (!requireGliding || candidate.isFallFlying) &&
                candidate.shouldBeAttacked() &&
                hasSpeed
        }
    }

    private fun hasLineOfSight(glider: LivingEntity): Boolean =
        !requireLineOfSight || player.hasLineOfSight(glider)

    private data class Aim(val rotation: Rotation, val flightTicks: Double, val predictedImpact: Vec3)

    private fun calculateAim(target: LivingEntity): Aim {
        val eye = player.eyePosition
        val knownMovement = player.position().subtract(player.lastPos)
        val ownVelocity = Vec3(
            knownMovement.x,
            if (player.onGround()) 0.0 else knownMovement.y,
            knownMovement.z,
        )
        val lagTicks = if (lagCompensation && !mc.hasSingleplayerServer()) {
            2.0 + player.ping / 100.0
        } else {
            0.0
        }
        val targetPosition = target.getEyePosition().add(target.deltaMovement.scale(lagTicks))

        return when (aimMode) {
            AimMode.INTERCEPT_POINT -> {
                val solution = InterceptElytraSolver.solveWindChargeIntercept(
                    eye,
                    ownVelocity,
                    targetPosition,
                    target.deltaMovement,
                    maxFlightTicks.toDouble(),
                )

                if (solution != null) {
                    val predictedImpact = InterceptElytraSolver.predictGliderLinear(
                        targetPosition,
                        target.deltaMovement,
                        solution.flightTicks,
                    )
                    Aim(solution.rotation, solution.flightTicks, predictedImpact)
                } else {
                    directAim(eye, target, targetPosition, lagTicks)
                }
            }

            AimMode.DIRECT -> directAim(eye, target, targetPosition, lagTicks)
        }
    }

    private fun directAim(eye: Vec3, target: LivingEntity, targetPosition: Vec3, lagTicks: Double): Aim {
        val flightTicks = InterceptElytraSolver.estimateFlightTicks(targetPosition.distanceTo(eye))
        val predicted = when (predictionMode) {
            PredictionMode.LINEAR -> InterceptElytraSolver.predictGliderLinear(
                targetPosition,
                target.deltaMovement,
                flightTicks,
                engagedMultiplier.toDouble(),
            )

            PredictionMode.SIMULATED -> PlayerSimulationCache.extrapolate(target)
                .getPositionInTicks(lagTicks + flightTicks)
        }

        return Aim(Rotation.lookingAt(predicted, eye), flightTicks, predicted)
    }

    private fun passesVerification(aim: Aim): Boolean {
        val result = TrajectoryInfoRenderer.getHypotheticalTrajectory(
            player,
            TrajectoryInfo.WIND_CHARGE,
            TrajectoryType.WIND_CHARGE,
            aim.rotation,
        ).runSimulation(maxFlightTicks + 1)

        return result.positions.any { it.distanceToSqr(aim.predictedImpact) <= 1.2 }
    }

    private enum class AimMode(override val tag: String) : Tagged {
        INTERCEPT_POINT("InterceptPoint"),
        DIRECT("Direct"),
    }

    private enum class PredictionMode(override val tag: String) : Tagged {
        LINEAR("Linear"),
        SIMULATED("Simulated"),
    }
}
