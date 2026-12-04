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
package net.ccbluex.liquidbounce.features.module.modules.combat.aimbot.autobow.enshuu

import net.ccbluex.agent.simulation.PositionExtrapolation
import net.ccbluex.liquidbounce.features.module.modules.combat.aimbot.autobow.enshuu.EnshuuInferenceClient.NUM_MODES
import net.ccbluex.liquidbounce.features.module.modules.combat.aimbot.autobow.enshuu.EnshuuInferenceClient.NUM_WAYPOINTS
import net.ccbluex.liquidbounce.features.module.modules.combat.aimbot.autobow.enshuu.EnshuuInferenceClient.PredictionResult
import net.ccbluex.liquidbounce.utils.render.trajectory.TrajectoryInfo
import net.minecraft.world.entity.EntityDimensions
import net.minecraft.world.phys.Vec3
import org.junit.jupiter.api.Test
import kotlin.math.abs
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class EnshuuClientAndBallisticsTest {

    private fun makeLinearPrediction(vx: Double, vy: Double, vz: Double): PredictionResult {
        val trajs = FloatArray(NUM_MODES * NUM_WAYPOINTS * 3)
        val sigmas = FloatArray(NUM_MODES * NUM_WAYPOINTS * 3) { 0.25f }
        val rhos = FloatArray(NUM_MODES * NUM_WAYPOINTS)
        val modeProbs = floatArrayOf(0.55f, 0.15f, 0.10f, 0.10f, 0.05f, 0.05f)
        val behProbs = FloatArray(6)

        for (m in 0 until NUM_MODES) {
            for (t in 0 until NUM_WAYPOINTS) {
                val dt = EnshuuInferenceClient.FUTURE_DT_SEC[t].toDouble()
                val base = (m * NUM_WAYPOINTS + t) * 3
                val scale = if (m == 0) 1.0 else 0.5
                trajs[base] = (vx * dt * scale).toFloat()
                trajs[base + 1] = (vy * dt * scale).toFloat()
                trajs[base + 2] = (vz * dt * scale).toFloat()
            }
        }

        return PredictionResult(
            42,
            true,
            0,
            50,
            0.0f,
            10.0,
            64.0,
            -20.0,
            trajs,
            sigmas,
            rhos,
            modeProbs,
            behProbs,
        )
    }

    @Test
    fun testPredictionInterpolationContinuityAndBounds() {
        val pred = makeLinearPrediction(vx = 4.0, vy = 0.0, vz = -2.0)

        val off0 = pred.interpolateModeOffset(0, 0.0)
        assertEquals(0.0, off0[0], 1e-6)
        assertEquals(0.0, off0[1], 1e-6)
        assertEquals(0.0, off0[2], 1e-6)

        val offSub = pred.interpolateModeOffset(0, 0.05)
        assertEquals(0.20, offSub[0], 1e-4)
        assertEquals(0.0, offSub[1], 1e-4)
        assertEquals(-0.10, offSub[2], 1e-4)

        val worldMid = pred.interpolateModeWorldPos(0, 0.55)
        assertEquals(10.0 + 4.0 * 0.55, worldMid[0], 1e-3)
        assertEquals(64.0, worldMid[1], 1e-3)
        assertEquals(-20.0 - 2.0 * 0.55, worldMid[2], 1e-3)

        val worldClamped = pred.interpolateModeWorldPos(0, 7.0)
        assertEquals(10.0 + 4.0 * 5.0, worldClamped[0], 1e-3)
        assertEquals(-20.0 - 2.0 * 5.0, worldClamped[2], 1e-3)
        assertEquals(0, pred.topMode())
    }

    @Test
    fun testUnobstructedBallisticsEstimateOnStationaryAndMovingTargets() {
        val pred = makeLinearPrediction(vx = 4.3, vy = 0.0, vz = 1.2)
        val liveTargetPos = Vec3(22.0, 64.0, 12.0)
        val sourcePos = Vec3(0.0, 65.62, 0.0)
        val dims = EntityDimensions.scalable(0.6f, 1.8f)

        val extrapMoving = EnshuuBallistics.createExtrapolation(
            pred = pred,
            mode = 0,
            currentTick = 100,
            predTick = 100,
            liveTargetPos = liveTargetPos,
        )
        val estMoving = EnshuuBallistics.estimateUnobstructedBallistics(
            trajectoryInfo = TrajectoryInfo.BOW_FULL_PULL,
            sourcePos = sourcePos,
            targetDimensions = dims,
            extrapolation = extrapMoving,
        )
        assertNotNull(estMoving)
        assertTrue(estMoving.rotation.yaw.isFinite() && estMoving.rotation.pitch.isFinite())
        assertTrue(estMoving.deltaTImpactSec in 0.1f..2.0f)
        assertTrue(abs(estMoving.rayDir.length() - 1.0) < 1e-4)
        assertTrue(estMoving.impactFeetPos.x > liveTargetPos.x)

        val estZeroVx = EnshuuBallistics.estimateUnobstructedBallistics(
            trajectoryInfo = TrajectoryInfo.BOW_FULL_PULL,
            sourcePos = sourcePos,
            targetDimensions = dims,
            extrapolation = PositionExtrapolation.constant(liveTargetPos),
        )
        assertNotNull(estZeroVx)
        assertTrue(estZeroVx.rotation.pitch < 0f)
    }

    @Test
    fun testDynamicEightModePredictionSupport() {
        val k = 8
        val trajs = FloatArray(k * NUM_WAYPOINTS * 3)
        val sigmas = FloatArray(k * NUM_WAYPOINTS * 3) { 0.2f }
        val rhos = FloatArray(k * NUM_WAYPOINTS)
        val modeProbs = floatArrayOf(0.05f, 0.05f, 0.05f, 0.05f, 0.05f, 0.10f, 0.15f, 0.50f)
        val behProbs = FloatArray(6)

        for (t in 0 until NUM_WAYPOINTS) {
            val dt = EnshuuInferenceClient.FUTURE_DT_SEC[t].toDouble()
            val base = (7 * NUM_WAYPOINTS + t) * 3
            trajs[base] = 0.0f
            trajs[base + 1] = 0.0f
            trajs[base + 2] = (-2.0 * dt).toFloat()
        }

        val pred = PredictionResult(
            99,
            true,
            0,
            60,
            0.0f,
            0.0,
            64.0,
            0.0,
            trajs,
            sigmas,
            rhos,
            modeProbs,
            behProbs,
        )

        assertEquals(8, pred.numModes())
        assertEquals(7, pred.topMode())
        val off1s = pred.interpolateModeOffset(7, 1.0)
        assertEquals(-2.0, off1s[2], 1e-4)
    }
}
