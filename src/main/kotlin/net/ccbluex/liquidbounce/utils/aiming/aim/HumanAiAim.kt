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
package net.ccbluex.liquidbounce.utils.aiming.aim

import net.ccbluex.liquidbounce.config.types.group.ModeValueGroup
import net.ccbluex.liquidbounce.config.types.group.ValueGroup
import net.ccbluex.liquidbounce.deeplearn.DeepLearningEngine
import net.ccbluex.liquidbounce.deeplearn.ModelManager.models
import net.ccbluex.liquidbounce.deeplearn.data.CombatSample
import net.ccbluex.liquidbounce.deeplearn.models.TwoDimensionalRegressionModel
import net.ccbluex.liquidbounce.features.module.modules.render.debug.debugParameter
import net.ccbluex.liquidbounce.lang.translation
import net.ccbluex.liquidbounce.utils.aiming.RotationManager
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.aiming.data.RotationDelta
import net.ccbluex.liquidbounce.utils.aiming.utils.plus
import net.ccbluex.liquidbounce.utils.client.Chronometer
import net.ccbluex.liquidbounce.utils.client.chat
import net.ccbluex.liquidbounce.utils.client.logger
import net.ccbluex.liquidbounce.utils.client.markAsError
import net.ccbluex.liquidbounce.utils.entity.lastPos
import net.ccbluex.liquidbounce.utils.entity.lastRotation
import net.ccbluex.liquidbounce.utils.entity.squaredBoxedDistanceTo
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.phys.Vec3
import java.lang.ref.WeakReference
import kotlin.time.DurationUnit
import kotlin.time.measureTimedValue

class HumanAiAim(
    parent: ModeValueGroup<*>,
    private val fallback: Aim,
) : Aim("HumanAI", parent, listOf("AI", "Minarai")) {

    private val model = modes<TwoDimensionalRegressionModel>("Model", 0) { local ->
        val ref = WeakReference(local)
        models.onChanged {
            val target = ref.get() ?: return@onChanged
            runCatching {
                val active = target.activeMode.tag
                target.modes = models.modes
                target.setByString(
                    target.modes.firstOrNull { choice -> choice.tag == active }?.tag ?: models.activeMode.tag,
                )
            }.onFailure { error ->
                logger.error("Failed to sync AI model selection after model reload.", error)
            }
        }

        models.modes.toTypedArray()
    }

    private val correction by float("Correction", 0.02f, 0f..1f)

    private class OutputMultiplier : ValueGroup("OutputMultiplier") {
        val yaw by float("Yaw", 1.5f, 0.5f..2f)
        val pitch by float("Pitch", 1f, 0.5f..2f)
    }

    private val outputMultiplier = tree(OutputMultiplier())

    private var isFallingBack = false

    override fun turn(view: Rotation, goal: AimGoal, isFresh: Boolean): RotationDelta {
        val output = predict(view, goal)
        if (output == null) {
            val delta = fallback.turn(view, goal, isFresh || !isFallingBack)
            isFallingBack = true
            return delta
        }
        isFallingBack = false

        val yaw = output[0] * outputMultiplier.yaw
        val pitch = output[1] * outputMultiplier.pitch
        val rest = (view + RotationDelta(yaw, pitch)).rotationDeltaTo(goal.rotation)
        return RotationDelta(yaw + rest.deltaYaw * correction, pitch + rest.deltaPitch * correction)
    }

    override fun ticksToReach(from: Rotation, goal: AimGoal) = fallback.ticksToReach(from, goal)

    private fun predict(view: Rotation, goal: AimGoal): FloatArray? {
        if (!DeepLearningEngine.isInitialized) {
            if (notice.hasElapsed(5000L)) {
                chat(markAsError(translation("liquidbounce.unsupportedDeepLearning")))
                chat(markAsError(translation("liquidbounce.rotationSystem.angleSmooth.ai.fallback", fallback.name)))
                notice.reset()
            }
            return null
        }

        val entity = goal.entity as? LivingEntity
        val last = RotationManager.lastRotation ?: player.lastRotation
        val total = view.rotationDeltaTo(goal.rotation)
        debugParameter("DeltaYaw") { total.deltaYaw }
        debugParameter("DeltaPitch") { total.deltaPitch }

        val sample = CombatSample(
            currentVector = view.directionVector,
            previousVector = last.directionVector,
            targetVector = goal.rotation.directionVector,
            velocityDelta = last.rotationDeltaTo(view).toVec2f(),
            playerDiff = player.position().subtract(player.lastPos),
            targetDiff = entity?.let { it.position().subtract(it.lastPos) } ?: Vec3.ZERO,
            hurtTime = entity?.hurtTime ?: 10,
            distance = entity?.let { player.squaredBoxedDistanceTo(it).toFloat() } ?: 3f,
            age = 0,
        )
        val (output, time) = runCatching {
            measureTimedValue { model.activeMode.predict(sample.asInput) }
        }.getOrElse { return null }
        if (output.size < 2 || !output[0].isFinite() || !output[1].isFinite()) {
            return null
        }
        debugParameter("Output [0]") { output[0] }
        debugParameter("Output [1]") { output[1] }
        debugParameter("Time") { "${time.toString(DurationUnit.MILLISECONDS, 2)} ms" }
        return output
    }

    private companion object {
        val notice = Chronometer()
    }

}
