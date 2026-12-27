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

import net.minecraft.util.Mth
import net.minecraft.world.entity.LivingEntity
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin

private const val AIR_HORIZONTAL_DRAG = 0.91

internal class AutoBowRolloutState(
    var x: Double,
    var y: Double,
    var z: Double,
    var vx: Double,
    var vy: Double,
    var vz: Double,
    var svx: Double,
    var svz: Double,
    var fvx: Double,
    var fvz: Double,
    var yRot: Double,
    var onGround: Boolean,
    var jumpCooldown: Int,
    var enteredIsland: Boolean = false,
)

internal class AutoBowRolloutConfig(
    val kinematics: AutoBowMotionKinematics,
    val scene: AutoBowSceneContext,
    val spec: AutoBowModeSpec,
    val baseDec: Double,
    val ws: Double,
    val rf: Double,
    val rs: Double,
)

internal object AutoBowMotionSteering {

    fun rollout(
        terrain: AutoBowTerrainQuery,
        k: AutoBowMotionKinematics,
        scene: AutoBowSceneContext,
        spec: AutoBowModeSpec,
    ): AutoBowPredictedPath {
        val xs = DoubleArray(HORIZON_TICKS + 1)
        val ys = DoubleArray(HORIZON_TICKS + 1)
        val zs = DoubleArray(HORIZON_TICKS + 1)
        val d = scene.decay
        val config = AutoBowRolloutConfig(
            kinematics = k,
            scene = scene,
            spec = spec,
            baseDec = d.decayTick.pow(spec.decayMult).coerceIn(0.58, 0.998),
            ws = (d.wSlowEff.pow(spec.decayMult) * spec.wsScale).coerceIn(0.0, 0.99),
            rf = d.rFast.pow(spec.decayMult).coerceIn(0.55, 0.96),
            rs = d.rSlow.pow(0.65 + 0.35 * spec.decayMult).coerceIn(0.75, spec.rsCap),
        )
        val state = initialRolloutState(terrain, k, scene, config)
        xs[0] = state.x
        ys[0] = state.y
        zs[0] = state.z
        for (step in 1..HORIZON_TICKS) {
            advanceStep(terrain, state, config, step)
            xs[step] = state.x
            ys[step] = state.y
            zs[step] = state.z
        }
        return AutoBowPredictedPath(xs, ys, zs, DoubleArray(0))
    }

    fun syncComponents(s: AutoBowRolloutState, ws: Double) {
        s.svx = s.vx * ws
        s.svz = s.vz * ws
        s.fvx = s.vx - s.svx
        s.fvz = s.vz - s.svz
    }

    private fun initialRolloutState(
        terrain: AutoBowTerrainQuery,
        k: AutoBowMotionKinematics,
        scene: AutoBowSceneContext,
        config: AutoBowRolloutConfig,
    ): AutoBowRolloutState {
        var onGround = k.onGround
        var vy = k.vy
        if (!k.isInSlowMedium) {
            if (abs(vy) < 0.05 && terrain.isGrounded(k.pos.x, k.pos.y, k.pos.z)) {
                onGround = true
                vy = 0.0
            } else if (!terrain.isGrounded(k.pos.x, k.pos.y, k.pos.z) &&
                abs(vy) < 0.01 &&
                !k.isSneaking &&
                k.stats.recentYDisp4 >= 0.08
            ) {
                onGround = false
            }
        }
        val svx = scene.decay.macroVx * config.ws
        val svz = scene.decay.macroVz * config.ws
        return AutoBowRolloutState(
            x = k.pos.x,
            y = k.pos.y,
            z = k.pos.z,
            vx = scene.vx0,
            vy = vy,
            vz = scene.vz0,
            svx = svx,
            svz = svz,
            fvx = scene.vx0 - svx,
            fvz = scene.vz0 - svz,
            yRot = k.yRot,
            onGround = onGround,
            jumpCooldown = if (config.spec.hopDelay >= 0) config.spec.hopDelay else 999,
        )
    }

    private fun advanceStep(
        terrain: AutoBowTerrainQuery,
        s: AutoBowRolloutState,
        c: AutoBowRolloutConfig,
        step: Int,
    ) {
        if (c.kinematics.isInSlowMedium) {
            advanceSlowMedium(terrain, s)
            return
        }
        applyYawSteering(s, c, step)
        updateHorizontalVelocity(s, c, step)
        if (c.scene.chaseActive) {
            applyOpponentChase(s, c, step)
        }
        if (step >= 2) {
            AutoBowMotionCollision.applyCorridorLookAhead(terrain, s, c)
        }
        applyPeriodicHop(s, c)
        AutoBowMotionCollision.advanceHorizontal(terrain, s, c, step)
        if (!s.onGround) {
            AutoBowMotionCollision.advanceVerticalAir(terrain, s, c)
        }
    }

    private fun advanceSlowMedium(terrain: AutoBowTerrainQuery, s: AutoBowRolloutState) {
        s.vx *= 0.86
        s.vy *= 0.86
        s.vz *= 0.86
        val nx = s.x + s.vx
        val ny = s.y + s.vy
        val nz = s.z + s.vz
        if (!terrain.collides(nx, ny, nz)) {
            s.x = nx
            s.y = ny
            s.z = nz
        } else {
            s.vx *= 0.3
            s.vy *= 0.3
            s.vz *= 0.3
        }
    }

    private fun applyYawSteering(s: AutoBowRolloutState, c: AutoBowRolloutConfig, step: Int) {
        val spd = hypot(s.vx, s.vz)
        if (spd <= 0.04 || c.scene.align <= 0.30 || c.scene.bridgingMode) {
            return
        }
        s.yRot += c.kinematics.omega * 0.72.pow(step) * 0.45 * c.spec.steerScale
        val headingDeg = Math.toDegrees(atan2(-s.vx, s.vz))
        val deltaDeg = Mth.wrapDegrees((s.yRot - headingDeg).toFloat()).toDouble()
        if (abs(deltaDeg) < 85.0) {
            val alpha = minOf(0.45, 0.18 * c.spec.steerScale * (if (s.onGround) 1.0 else 0.22))
            val newRad = Math.toRadians(headingDeg + deltaDeg * alpha)
            s.vx = -sin(newRad) * spd
            s.vz = cos(newRad) * spd
            val slowSpd = hypot(s.svx, s.svz)
            if (slowSpd > 1.0E-4) {
                s.svx = -sin(newRad) * slowSpd
                s.svz = cos(newRad) * slowSpd
                s.fvx = s.vx - s.svx
                s.fvz = s.vz - s.svz
            }
        }
    }

    private fun updateHorizontalVelocity(s: AutoBowRolloutState, c: AutoBowRolloutConfig, step: Int) {
        val spd = hypot(s.vx, s.vz)
        if (!s.onGround) {
            updateAirHorizontal(s, c, spd)
            return
        }
        val target = c.scene.accelTarget
        if (target > 0.0 && step <= 4 && spd > 0.03 && spd < target) {
            val scale = (0.546 * spd + 0.454 * target) / spd
            s.vx *= scale
            s.vz *= scale
            s.svx *= scale
            s.svz *= scale
            return
        }
        s.fvx *= c.rf
        s.fvz *= c.rf
        s.svx *= c.rs
        s.svz *= c.rs
        if (step >= 7 && c.spec.lateCap < 1.0) {
            s.svx *= c.spec.lateCap
            s.svz *= c.spec.lateCap
        }
        if (s.enteredIsland && step >= 6) {
            s.svx *= 0.94
            s.svz *= 0.94
        }
        s.vx = s.fvx + s.svx
        s.vz = s.fvz + s.svz
        if (c.scene.isAdad && step >= 3) {
            s.vx += (c.kinematics.context.meanX24 - s.x) * 0.06
            s.vz += (c.kinematics.context.meanZ24 - s.z) * 0.06
        }
    }

    private fun updateAirHorizontal(s: AutoBowRolloutState, c: AutoBowRolloutConfig, spd: Double) {
        if (spd > 0.04) {
            val airAccel = (if (c.kinematics.isSprinting) 0.0255 else 0.020) * c.baseDec.pow(3)
            val ax: Double
            val az: Double
            if (c.scene.align > 0.4) {
                val rad = Math.toRadians(s.yRot)
                ax = -sin(rad) * airAccel
                az = cos(rad) * airAccel
            } else {
                ax = (s.vx / spd) * airAccel * 0.7
                az = (s.vz / spd) * airAccel * 0.7
            }
            s.vx = s.vx * AIR_HORIZONTAL_DRAG + ax
            s.vz = s.vz * AIR_HORIZONTAL_DRAG + az
        } else {
            s.vx *= AIR_HORIZONTAL_DRAG
            s.vz *= AIR_HORIZONTAL_DRAG
        }
        syncComponents(s, c.ws)
    }

    private fun applyOpponentChase(s: AutoBowRolloutState, c: AutoBowRolloutConfig, step: Int) {
        val other = c.kinematics.context.nearestOther ?: return
        val oppT = minOf(12.0, step * 0.55)
        val ox = other.pos.x + other.vx * oppT
        val oz = other.pos.z + other.vz * oppT
        val rx = ox - s.x
        val rz = oz - s.z
        val dist = hypot(rx, rz)
        if (dist <= 2.2) {
            return
        }
        val ux = rx / dist
        val uz = rz / dist
        val vToward = s.vx * ux + s.vz * uz
        val wantV = minOf(0.25, 0.065 * (dist - 2.1))
        if (vToward >= wantV) {
            return
        }
        val gain = 0.095 * (if (s.onGround) 1.0 else 0.55) * 0.94.pow(step)
        val dv = minOf(0.085, (wantV - vToward) * gain * 3.5)
        s.vx += ux * dv
        s.vz += uz * dv
        s.svx += ux * dv * c.ws
        s.svz += uz * dv * c.ws
        s.fvx = s.vx - s.svx
        s.fvz = s.vz - s.svz
    }

    private fun applyPeriodicHop(s: AutoBowRolloutState, c: AutoBowRolloutConfig) {
        val canHop = c.spec.hopDelay >= 0 &&
            s.onGround &&
            s.jumpCooldown <= 0 &&
            (hypot(s.vx, s.vz) > 0.14 || c.scene.inMelee)
        if (canHop && (c.scene.align > 0.55 || c.scene.inMelee || c.kinematics.context.airFraction40 > 0.20)) {
            s.vy = LivingEntity.BASE_JUMP_POWER.toDouble()
            s.onGround = false
            s.jumpCooldown = 11
            if (c.scene.sprintJumpBurst) {
                val rad = Math.toRadians(s.yRot)
                s.vx += -sin(rad) * 0.12
                s.vz += cos(rad) * 0.12
            }
        } else if (s.jumpCooldown > 0) {
            s.jumpCooldown--
        }
    }
}
