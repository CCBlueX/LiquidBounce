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

import net.minecraft.world.entity.LivingEntity
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin

internal object AutoBowMotionCollision {

    fun applyCorridorLookAhead(terrain: AutoBowTerrainQuery, s: AutoBowRolloutState, c: AutoBowRolloutConfig) {
        val spd = hypot(s.vx, s.vz)
        if (!s.onGround || c.scene.bridgingMode || spd <= 0.10 || c.scene.align <= 0.35) {
            return
        }
        val ux = s.vx / spd
        val uz = s.vz / spd
        val px = s.x + ux * 1.6
        val pz = s.z + uz * 1.6
        val blocked = terrain.collides(px, s.y, pz) ||
            terrain.floorBelow(x = px, y = s.y, z = pz, maxDrop = 2.5, maxRise = 1.15) == null
        if (!blocked) {
            return
        }
        val baseRad = atan2(-s.vx, s.vz)
        val lookRad = Math.toRadians(s.yRot)
        val offsets = doubleArrayOf(-30.0, 30.0, -55.0, 55.0, -85.0, 85.0)
        var bestScore = Double.NEGATIVE_INFINITY
        var bestX = 0.0
        var bestZ = 0.0
        for (offsetDeg in offsets) {
            val rad = baseRad + Math.toRadians(offsetDeg)
            val cx = -sin(rad)
            val cz = cos(rad)
            val tx = s.x + cx * 1.6
            val tz = s.z + cz * 1.6
            if (!terrain.collides(tx, s.y, tz) &&
                terrain.floorBelow(x = tx, y = s.y, z = tz, maxDrop = 2.0, maxRise = 1.0) != null
            ) {
                val score = cos(rad - lookRad) * 0.65 + cos(Math.toRadians(offsetDeg)) * 0.45
                if (score > bestScore) {
                    bestScore = score
                    bestX = cx
                    bestZ = cz
                }
            }
        }
        if (bestScore.isFinite()) {
            s.vx = (0.74 * ux + 0.26 * bestX) * spd
            s.vz = (0.74 * uz + 0.26 * bestZ) * spd
        } else {
            s.vx *= 0.72
            s.vz *= 0.72
            AutoBowMotionSteering.syncComponents(s, c.ws)
        }
    }

    fun advanceHorizontal(
        terrain: AutoBowTerrainQuery,
        s: AutoBowRolloutState,
        c: AutoBowRolloutConfig,
        step: Int,
    ) {
        var nx = s.x + s.vx
        var nz = s.z + s.vz
        val spd = hypot(s.vx, s.vz)

        if (s.onGround && !c.scene.bridgingMode && spd > 0.08) {
            val centered = centerOnNarrowBridge(
                terrain = terrain, s = s, c = c, nx = nx, nz = nz, spd = spd, step = step,
            )
            nx = centered.first
            nz = centered.second
        }
        if (s.onGround && !c.scene.bridgingMode && spd > 0.14 && c.scene.align > 0.45) {
            anticipateLedgeJump(terrain, s, spd)
        }
        if (terrain.collides(nx, s.y, nz)) {
            handleWallOrStep(terrain = terrain, s = s, c = c, nx = nx, nz = nz)
            return
        }
        if (s.onGround && !c.scene.bridgingMode && spd > 0.04) {
            advanceGroundedOpen(terrain = terrain, s = s, c = c, nx = nx, nz = nz)
            return
        }
        s.x = nx
        s.z = nz
        if (c.scene.bridgingMode) {
            s.onGround = true
            s.vy = 0.0
            if (c.scene.climbRate > 0.0) {
                s.y += c.scene.climbRate * 0.93.pow(step)
            }
        }
    }

    fun advanceVerticalAir(terrain: AutoBowTerrainQuery, s: AutoBowRolloutState, c: AutoBowRolloutConfig) {
        val gravity = LivingEntity.DEFAULT_BASE_GRAVITY
        val ny = s.y + s.vy
        if (s.vy > 0.0 && terrain.collides(s.x, ny, s.z)) {
            s.vy = 0.0
            return
        }
        if (s.vy <= 0.0 && tryLandOrRescue(terrain, s, c, ny)) {
            return
        }
        s.y = ny
        s.vy = (s.vy - gravity) * AIR_VERTICAL_DRAG
    }

    private fun tryLandOrRescue(
        terrain: AutoBowTerrainQuery,
        s: AutoBowRolloutState,
        c: AutoBowRolloutConfig,
        ny: Double,
    ): Boolean {
        val floor = terrain.floorBelow(
            x = s.x,
            y = s.y,
            z = s.z,
            maxDrop = maxOf(0.4, -s.vy + 0.15),
            maxRise = 0.1,
        )
        if (floor != null && ny <= floor + 0.02) {
            s.y = floor
            s.vy = 0.0
            s.onGround = true
            if (c.spec.hopDelay >= 0) {
                s.jumpCooldown = 0
            }
            return true
        }
        val canRescue = !c.scene.deepFalling &&
            ny <= c.kinematics.pos.y + 0.05 &&
            terrain.floorBelow(x = s.x, y = s.y, z = s.z, maxDrop = 4.5, maxRise = 0.1) == null
        if (!canRescue) {
            return false
        }
        val safe = terrain.nearestFloorAround(
            x = s.x,
            y = c.kinematics.pos.y + 0.3,
            z = s.z,
            maxDrop = 0.9,
            maxRise = 0.25,
        ) ?: return false
        s.x = safe.x
        s.y = safe.y
        s.z = safe.z
        s.vy = 0.0
        s.onGround = true
        if (c.spec.hopDelay >= 0) {
            s.jumpCooldown = 0
        }
        return true
    }

    private fun centerOnNarrowBridge(
        terrain: AutoBowTerrainQuery,
        s: AutoBowRolloutState,
        c: AutoBowRolloutConfig,
        nx: Double,
        nz: Double,
        spd: Double,
        step: Int,
    ): Pair<Double, Double> {
        val leftX = -s.vz / spd
        val leftZ = s.vx / spd
        val hasLeft = terrain.floorBelow(x = nx + leftX, y = s.y, z = nz + leftZ, maxDrop = 2.0, maxRise = 0.6) != null
        val hasRight = terrain.floorBelow(
            x = nx - leftX,
            y = s.y,
            z = nz - leftZ,
            maxDrop = 2.0,
            maxRise = 0.6,
        ) != null
        if (!hasLeft && !hasRight &&
            terrain.floorBelow(x = nx, y = s.y, z = nz, maxDrop = 1.5, maxRise = 0.6) != null
        ) {
            val lat = (floor(nx) + 0.5 - nx) * leftX + (floor(nz) + 0.5 - nz) * leftZ
            return (nx + leftX * lat * 0.35) to (nz + leftZ * lat * 0.35)
        }
        if (c.scene.isBridge && !s.enteredIsland && hasLeft && hasRight && step >= 4) {
            val hasLeft2 = terrain.floorBelow(
                x = nx + leftX * 2.0,
                y = s.y,
                z = nz + leftZ * 2.0,
                maxDrop = 2.0,
                maxRise = 0.6,
            ) != null
            val hasRight2 = terrain.floorBelow(
                x = nx - leftX * 2.0,
                y = s.y,
                z = nz - leftZ * 2.0,
                maxDrop = 2.0,
                maxRise = 0.6,
            ) != null
            if (hasLeft2 && hasRight2) {
                s.enteredIsland = true
            }
        }
        return nx to nz
    }

    private fun anticipateLedgeJump(terrain: AutoBowTerrainQuery, s: AutoBowRolloutState, spd: Double) {
        val lx = s.x + (s.vx / spd) * 0.75
        val lz = s.z + (s.vz / spd) * 0.75
        if (!terrain.collides(lx, s.y, lz)) {
            return
        }
        val stepTop = terrain.floorBelow(x = lx, y = s.y + 0.55, z = lz, maxDrop = 0.6, maxRise = 0.75)
        if (stepTop != null && stepTop - s.y in 0.62..1.25 && !terrain.collides(lx, stepTop, lz)) {
            s.vy = LivingEntity.BASE_JUMP_POWER.toDouble()
            s.onGround = false
        }
    }

    private fun advanceGroundedOpen(
        terrain: AutoBowTerrainQuery,
        s: AutoBowRolloutState,
        c: AutoBowRolloutConfig,
        nx: Double,
        nz: Double,
    ) {
        val floorNext = terrain.floorBelow(x = nx, y = s.y, z = nz, maxDrop = 2.5, maxRise = 0.65)
        if (floorNext == null) {
            handleVoidEdge(terrain = terrain, s = s, c = c, nx = nx, nz = nz)
            return
        }
        s.x = nx
        s.z = nz
        if (floorNext in (s.y - 0.62)..(s.y + 0.62)) {
            s.y = floorNext
            s.vy = 0.0
            s.onGround = true
        } else if (floorNext < s.y - 0.62) {
            s.onGround = false
        }
    }

    private fun handleWallOrStep(
        terrain: AutoBowTerrainQuery,
        s: AutoBowRolloutState,
        c: AutoBowRolloutConfig,
        nx: Double,
        nz: Double,
    ) {
        val stepTop = terrain.floorBelow(x = nx, y = s.y + 0.55, z = nz, maxDrop = 0.6, maxRise = 0.65)
        if (stepTop != null && stepTop - s.y <= 0.62 && !terrain.collides(nx, stepTop, nz)) {
            s.x = nx
            s.y = stepTop
            s.z = nz
            s.onGround = true
            s.vy = 0.0
            return
        }
        if (stepTop != null && stepTop - s.y <= 1.25 && !terrain.collides(nx, stepTop, nz) && c.scene.align > 0.25) {
            s.x = nx
            s.z = nz
            if (s.onGround) {
                s.vy = LivingEntity.BASE_JUMP_POWER.toDouble()
                s.onGround = false
            }
            s.y = minOf(stepTop, s.y + maxOf(0.30, s.vy))
            return
        }
        val canX = !terrain.collides(nx, s.y, s.z)
        val canZ = !terrain.collides(s.x, s.y, nz)
        when {
            canX && !canZ -> {
                s.x = nx
                s.vz = 0.0
                s.vx *= 0.75
            }
            canZ && !canX -> {
                s.z = nz
                s.vx = 0.0
                s.vz *= 0.75
            }
            else -> {
                s.vx *= 0.2
                s.vz *= 0.2
            }
        }
        AutoBowMotionSteering.syncComponents(s, c.ws)
    }

    private fun handleVoidEdge(
        terrain: AutoBowTerrainQuery,
        s: AutoBowRolloutState,
        c: AutoBowRolloutConfig,
        nx: Double,
        nz: Double,
    ) {
        val spd = hypot(s.vx, s.vz)
        val ux = s.vx / spd
        val uz = s.vz / spd
        val hasLanding = (2..4).any { dist ->
            terrain.floorBelow(
                x = s.x + ux * dist,
                y = s.y + 0.5,
                z = s.z + uz * dist,
                maxDrop = 2.5,
                maxRise = 0.6,
            ) != null
        }
        if (spd > 0.16 && c.scene.align > 0.4 && hasLanding) {
            s.x = nx
            s.z = nz
            s.vy = LivingEntity.BASE_JUMP_POWER.toDouble()
            s.onGround = false
            return
        }
        val redirected = findBridgeTurn(terrain, s, spd)
        if (redirected != null) {
            s.vx = redirected.first * spd * 0.85
            s.vz = redirected.second * spd * 0.85
            s.x += s.vx
            s.z += s.vz
        } else {
            s.vx *= 0.15
            s.vz *= 0.15
        }
        AutoBowMotionSteering.syncComponents(s, c.ws)
    }

    private fun findBridgeTurn(
        terrain: AutoBowTerrainQuery,
        s: AutoBowRolloutState,
        spd: Double,
    ): Pair<Double, Double>? {
        val baseRad = atan2(-s.vx, s.vz)
        val lookRad = Math.toRadians(s.yRot)
        val offsets = doubleArrayOf(-25.0, 25.0, -50.0, 50.0, -85.0, 85.0)
        var bestScore = Double.NEGATIVE_INFINITY
        var bestDir: Pair<Double, Double>? = null
        val step1 = maxOf(spd, 0.35)

        for (offsetDeg in offsets) {
            val rad = baseRad + Math.toRadians(offsetDeg)
            val cx = -sin(rad)
            val cz = cos(rad)
            val tx1 = s.x + cx * step1
            val tz1 = s.z + cz * step1
            val tx2 = s.x + cx * 0.9
            val tz2 = s.z + cz * 0.9
            val walkable = terrain.floorBelow(x = tx1, y = s.y, z = tz1, maxDrop = 1.5, maxRise = 0.6) != null &&
                terrain.floorBelow(x = tx2, y = s.y, z = tz2, maxDrop = 1.5, maxRise = 0.6) != null &&
                !terrain.collides(tx1, s.y, tz1)
            if (walkable) {
                val score = cos(rad - lookRad) * 0.7 + cos(Math.toRadians(offsetDeg)) * 0.5
                if (score > bestScore) {
                    bestScore = score
                    bestDir = cx to cz
                }
            }
        }
        return bestDir
    }
}
