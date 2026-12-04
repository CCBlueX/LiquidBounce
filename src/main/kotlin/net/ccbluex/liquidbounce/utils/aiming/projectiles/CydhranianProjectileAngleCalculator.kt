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

package net.ccbluex.liquidbounce.utils.aiming.projectiles

import net.ccbluex.agent.simulation.PositionExtrapolation
import net.ccbluex.fastutil.component1
import net.ccbluex.fastutil.component2
import net.ccbluex.liquidbounce.features.module.modules.combat.aimbot.ModuleProjectileAimbot
import net.ccbluex.liquidbounce.features.module.modules.render.debug.DebuggedLineSegment
import net.ccbluex.liquidbounce.features.module.modules.render.debug.debugGeometry
import net.ccbluex.liquidbounce.render.engine.type.Color4b
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.client.mc
import net.ccbluex.liquidbounce.utils.math.findFunctionMinimumByBisect
import net.ccbluex.liquidbounce.utils.math.withLength
import net.ccbluex.liquidbounce.utils.render.trajectory.TrajectoryInfo
import net.minecraft.core.BlockPos
import net.minecraft.world.entity.EntityDimensions
import net.minecraft.world.level.ClipContext
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import net.minecraft.world.phys.shapes.CollisionContext
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.ln
import kotlin.math.pow

private const val MAX_SEARCH_TICKS = 160.0
private const val ROOT_TOLERANCE = 0.05
private const val HITBOX_EDGE_INSET = 0.05
private const val HITBOX_Y_INSET = 0.08
private const val SIMULATION_TICK_PADDING = 3

/**
 * Implements the analytical discrete-tick angle calculator described by Cydhra
 * ([see here](https://gitlab.com/Cydhra/Vibrant/-/blob/master/doc/main.pdf)),
 * enhanced with multi-root travel-time search (flat & high arcs) and curved-trajectory
 * obstacle clearance verification against the predicted target hitbox.
 */
object CydhranianProjectileAngleCalculator : ProjectileAngleCalculator {

    /**
     * @param sourcePos the position the projectile originates from (usually the player's eyePos)
     */
    override fun calculateAngleFor(
        projectileInfo: TrajectoryInfo,
        sourcePos: Vec3,
        targetPosFunction: PositionExtrapolation,
        targetShape: EntityDimensions
    ): Rotation? {
        return solve(
            projectileInfo = projectileInfo,
            sourcePos = sourcePos,
            targetPosFunction = targetPosFunction,
            targetShape = targetShape,
            requireClearPath = false,
        )
    }

    /**
     * Calculates a shooting angle that is verified to hit the predicted [targetShape] along
     * the actual curved projectile trajectory without colliding with world blocks.
     * Returns `null` if no unobstructed trajectory exists.
     */
    fun calculateVerifiedAngleFor(
        projectileInfo: TrajectoryInfo,
        sourcePos: Vec3,
        targetPosFunction: PositionExtrapolation,
        targetShape: EntityDimensions
    ): Rotation? {
        return solve(
            projectileInfo = projectileInfo,
            sourcePos = sourcePos,
            targetPosFunction = targetPosFunction,
            targetShape = targetShape,
            requireClearPath = true,
        )
    }

    private fun solve(
        projectileInfo: TrajectoryInfo,
        sourcePos: Vec3,
        targetPosFunction: PositionExtrapolation,
        targetShape: EntityDimensions,
        requireClearPath: Boolean,
    ): Rotation? {
        if (projectileInfo.initialVelocity <= 1e-6 || abs(projectileInfo.drag - 1.0) < 1e-9) {
            return null
        }

        val spawnPos = sourcePos.add(0.0, PROJECTILE_SPAWN_Y_OFFSET, 0.0)
        val centerOffset = Vec3(0.0, targetShape.height * 0.5, 0.0)

        val centerRoots = findTravelTimeSolutions(
            trajectoryInfo = projectileInfo,
            spawnPos = spawnPos,
            positionFunction = targetPosFunction,
            boxOffset = centerOffset,
        )

        var fallbackRotation: Rotation? = null
        val firstCenterRoot = centerRoots.firstOrNull()
        if (firstCenterRoot != null) {
            val centerDir = directionForTime(
                trajectoryInfo = projectileInfo,
                spawnPos = spawnPos,
                positionFunction = targetPosFunction,
                boxOffset = centerOffset,
                ticks = firstCenterRoot,
            )
            if (centerDir != null) {
                val rot = Rotation.fromRotationVec(centerDir)
                fallbackRotation = rot

                emitInboundDebug(projectileInfo, firstCenterRoot, centerDir, targetPosFunction)

                if (isClear(projectileInfo, spawnPos, rot, targetPosFunction, targetShape, firstCenterRoot)) {
                    return rot
                }
            }
        }

        // Center flat arc was blocked or unavailable — search candidate points across the hitbox
        val basePos = targetPosFunction.getPositionInTicks(firstCenterRoot ?: 0.0)
        val candidateOffsets = buildCandidateOffsets(spawnPos, basePos, targetShape)

        clearFlatArc(projectileInfo, spawnPos, targetPosFunction, targetShape, candidateOffsets) { rot ->
            if (fallbackRotation == null) {
                fallbackRotation = rot
            }
        }?.let { return it }

        clearHighArc(
            projectileInfo,
            spawnPos,
            targetPosFunction,
            targetShape,
            centerOffset,
            centerRoots,
            candidateOffsets,
        )?.let { return it }

        return if (requireClearPath) null else fallbackRotation
    }

    private fun isClear(
        projectileInfo: TrajectoryInfo,
        spawnPos: Vec3,
        rotation: Rotation,
        targetPosFunction: PositionExtrapolation,
        targetShape: EntityDimensions,
        ticks: Double,
    ) = verifyCurvedTrajectory(
        trajectoryInfo = projectileInfo,
        spawnPos = spawnPos,
        rotation = rotation,
        targetPosFunction = targetPosFunction,
        targetShape = targetShape,
        maxTicks = ceil(ticks).toInt() + SIMULATION_TICK_PADDING,
    )

    // Pass 1: flat-arc solutions across candidate hitbox points
    private fun clearFlatArc(
        projectileInfo: TrajectoryInfo,
        spawnPos: Vec3,
        targetPosFunction: PositionExtrapolation,
        targetShape: EntityDimensions,
        candidateOffsets: List<Vec3>,
        onCandidate: (Rotation) -> Unit,
    ): Rotation? {
        for (offset in candidateOffsets) {
            val roots = findTravelTimeSolutions(projectileInfo, spawnPos, targetPosFunction, offset)
            val flatTicks = roots.firstOrNull() ?: continue
            val dir = directionForTime(projectileInfo, spawnPos, targetPosFunction, offset, flatTicks) ?: continue
            val rot = Rotation.fromRotationVec(dir)
            onCandidate(rot)
            if (isClear(projectileInfo, spawnPos, rot, targetPosFunction, targetShape, flatTicks)) {
                return rot
            }
        }
        return null
    }

    // Pass 2: high-arc solutions (e.g. lobbing over an intervening wall)
    private fun clearHighArc(
        projectileInfo: TrajectoryInfo,
        spawnPos: Vec3,
        targetPosFunction: PositionExtrapolation,
        targetShape: EntityDimensions,
        centerOffset: Vec3,
        centerRoots: List<Double>,
        candidateOffsets: List<Vec3>,
    ): Rotation? {
        val highArcOffsets = buildList {
            add(centerOffset)
            addAll(candidateOffsets.take(6))
        }
        for (offset in highArcOffsets) {
            val roots = if (offset == centerOffset) {
                centerRoots
            } else {
                findTravelTimeSolutions(projectileInfo, spawnPos, targetPosFunction, offset)
            }
            if (roots.size < 2) continue
            val highTicks = roots[1]
            val dir = directionForTime(projectileInfo, spawnPos, targetPosFunction, offset, highTicks) ?: continue
            val rot = Rotation.fromRotationVec(dir)
            if (isClear(projectileInfo, spawnPos, rot, targetPosFunction, targetShape, highTicks)) {
                return rot
            }
        }
        return null
    }

    private fun emitInboundDebug(
        trajectoryInfo: TrajectoryInfo,
        ticksUntilImpact: Double,
        initialDir: Vec3,
        positionFunction: PositionExtrapolation,
    ) {
        val entityPositionOnImpact = positionFunction.getPositionInTicks(ticksUntilImpact)
        val directionOnImpact = getVelocityOnImpact(trajectoryInfo, ticksUntilImpact, initialDir).normalize()
        ModuleProjectileAimbot.debugGeometry("inboundDirection") {
            DebuggedLineSegment(
                entityPositionOnImpact,
                entityPositionOnImpact.add(directionOnImpact.withLength(2.0)),
                Color4b.BLUE
            )
        }
    }

    private fun buildCandidateOffsets(
        spawnPos: Vec3,
        targetFeetPos: Vec3,
        dims: EntityDimensions,
    ): List<Vec3> {
        val h = dims.height.toDouble()
        val halfW = (dims.width * 0.5 - HITBOX_EDGE_INSET).coerceAtLeast(0.0)
        val minY = HITBOX_Y_INSET.coerceAtMost(h * 0.4)
        val maxY = (h - HITBOX_Y_INSET).coerceAtLeast(h * 0.6)
        val midY = h * 0.5
        val upperY = h * 0.78
        val lowerY = h * 0.25

        val horizDir = Vec3(targetFeetPos.x - spawnPos.x, 0.0, targetFeetPos.z - spawnPos.z)
        val right = if (horizDir.lengthSqr() > 1e-6) {
            val len = horizDir.length()
            Vec3(-horizDir.z / len, 0.0, horizDir.x / len)
        } else {
            Vec3(1.0, 0.0, 0.0)
        }

        fun sideOffset(sideScale: Double, y: Double) = Vec3(
            right.x * halfW * sideScale,
            y,
            right.z * halfW * sideScale,
        )

        return listOf(
            // Vertical center column (head / legs cover)
            Vec3(0.0, upperY, 0.0),
            Vec3(0.0, maxY, 0.0),
            Vec3(0.0, lowerY, 0.0),
            Vec3(0.0, minY, 0.0),
            // Horizontal sides at mid height (corner peeking / pillar)
            sideOffset(1.0, midY),
            sideOffset(-1.0, midY),
            // Sides at upper & lower height
            sideOffset(1.0, upperY),
            sideOffset(-1.0, upperY),
            sideOffset(1.0, lowerY),
            sideOffset(-1.0, lowerY),
            // Extreme corners
            sideOffset(1.0, maxY),
            sideOffset(-1.0, maxY),
            sideOffset(1.0, minY),
            sideOffset(-1.0, minY),
        )
    }

    private fun directionForTime(
        trajectoryInfo: TrajectoryInfo,
        spawnPos: Vec3,
        positionFunction: PositionExtrapolation,
        boxOffset: Vec3,
        ticks: Double,
    ): Vec3? {
        val dir = getDirectionByTime(
            trajectoryInfo = trajectoryInfo,
            enemyPosition = positionFunction.getPositionInTicks(ticks).add(boxOffset),
            playerHeadPosition = spawnPos,
            time = ticks,
        )
        if (!dir.x.isFinite() || !dir.y.isFinite() || !dir.z.isFinite() || dir.lengthSqr() < 1e-8) {
            return null
        }
        return dir
    }

    /**
     * Simulates the discrete Minecraft projectile trajectory tick-by-tick and checks whether it
     * intersects the predicted [targetShape] bounding box before hitting any solid block.
     */
    internal fun verifyCurvedTrajectory(
        trajectoryInfo: TrajectoryInfo,
        spawnPos: Vec3,
        rotation: Rotation,
        targetPosFunction: PositionExtrapolation,
        targetShape: EntityDimensions,
        maxTicks: Int,
    ): Boolean {
        val level = mc.level ?: return true
        val simTicks = maxTicks.coerceIn(1, MAX_SEARCH_TICKS.toInt())

        var pos = spawnPos
        var vel = rotation.directionVector.normalize().scale(trajectoryInfo.initialVelocity)
        val mutableBlockPos = BlockPos.MutableBlockPos()
        val collisionContext = CollisionContext.empty()

        for (tick in 1..simTicks) {
            if (pos.y < level.minY) {
                return false
            }

            val nextPos = pos.add(vel)
            val blockHit = level.clip(
                ClipContext(
                    pos,
                    nextPos,
                    ClipContext.Block.COLLIDER,
                    ClipContext.Fluid.NONE,
                    collisionContext,
                )
            )
            val segmentEnd = if (blockHit.type != HitResult.Type.MISS) {
                blockHit.location
            } else {
                nextPos
            }

            val targetFeet = targetPosFunction.getPositionInTicks(tick.toDouble())
            val targetBox = targetShape.makeBoundingBox(targetFeet)
            if (targetBox.clip(pos, segmentEnd).isPresent) {
                return true
            }

            if (blockHit.type != HitResult.Type.MISS) {
                return false
            }

            pos = nextPos
            val drag = if (!level.getFluidState(mutableBlockPos.set(pos.x, pos.y, pos.z)).isEmpty) {
                trajectoryInfo.dragInWater
            } else {
                trajectoryInfo.drag
            }
            vel = Vec3(vel.x * drag, vel.y * drag - trajectoryInfo.gravity, vel.z * drag)
        }

        return false
    }
}

private fun getDirectionByTime(
    trajectoryInfo: TrajectoryInfo,
    enemyPosition: Vec3,
    playerHeadPosition: Vec3,
    time: Double
): Vec3 {
    val vA = trajectoryInfo.initialVelocity
    val resistanceFactor = trajectoryInfo.drag
    val g = trajectoryInfo.gravity
    val dragPowT = resistanceFactor.pow(time)
    val denom = vA * (dragPowT - 1.0)

    return Vec3(
        (enemyPosition.x - playerHeadPosition.x) * (resistanceFactor - 1.0) / denom,
        (enemyPosition.y - playerHeadPosition.y) * (resistanceFactor - 1.0) / denom
            + g * (dragPowT - resistanceFactor * time + time - 1.0)
            / (vA * (resistanceFactor - 1.0) * (dragPowT - 1.0)),
        (enemyPosition.z - playerHeadPosition.z) * (resistanceFactor - 1.0) / denom
    )
}

private fun getVelocityOnImpact(trajectoryInfo: TrajectoryInfo, ticksPassed: Double, initialDir: Vec3): Vec3 {
    val dX = initialDir.x
    val dY = initialDir.y
    val dZ = initialDir.z

    val rProj = trajectoryInfo.drag
    val vProj = trajectoryInfo.initialVelocity
    val g = trajectoryInfo.gravity
    val t = ticksPassed

    val fResistance = rProj - 1.0

    return Vec3(
        (dX * rProj.pow(t) * ln(rProj) * vProj) / fResistance,
        (dY * fResistance * rProj.pow(t) * ln(rProj) * vProj - g * (rProj.pow(t) * ln(rProj) - rProj + 1.0))
            / fResistance.pow(2),
        (dZ * rProj.pow(t) * ln(rProj) * vProj) / fResistance
    )
}

/**
 * Scans for all valid travel-time roots (typically 1 flat arc and optionally 1 high arc)
 * where `|getDirectionByTime(t)| == 1.0`, refining each bracketed minimum via bisection.
 */
private fun findTravelTimeSolutions(
    trajectoryInfo: TrajectoryInfo,
    spawnPos: Vec3,
    positionFunction: PositionExtrapolation,
    boxOffset: Vec3,
): List<Double> {
    fun errorAt(ticks: Double): Double {
        val dir = getDirectionByTime(
            trajectoryInfo = trajectoryInfo,
            enemyPosition = positionFunction.getPositionInTicks(ticks).add(boxOffset),
            playerHeadPosition = spawnPos,
            time = ticks,
        )
        val len = dir.length()
        return if (len.isFinite()) abs(len - 1.0) else Double.POSITIVE_INFINITY
    }

    val roots = ArrayList<Double>(2)
    var prevT = 0.25
    var prevErr = errorAt(prevT)
    var currT = 0.5
    var currErr = errorAt(currT)

    while (currT < MAX_SEARCH_TICKS && roots.size < 2) {
        val nextT = (currT + searchStep(currT)).coerceAtMost(MAX_SEARCH_TICKS)
        val nextErr = errorAt(nextT)

        if (currErr <= prevErr && currErr < nextErr) {
            val refinedT = refinedRoot(prevT, nextT, ::errorAt)
            if (refinedT != null && (roots.isEmpty() || abs(refinedT - roots.last()) > 0.5)) {
                roots += refinedT
            }
        }

        prevT = currT
        prevErr = currErr
        currT = nextT
        currErr = nextErr
    }

    return roots
}

private fun searchStep(ticks: Double) = when {
    ticks < 10.0 -> 0.5
    ticks < 60.0 -> 1.0
    else -> 2.0
}

private fun refinedRoot(prevT: Double, nextT: Double, errorAt: (Double) -> Double): Double? {
    val (refinedT, refinedErr) = findFunctionMinimumByBisect(prevT, nextT, minDelta = 1e-4) { t ->
        errorAt(t)
    }
    return refinedT.takeIf { refinedErr <= ROOT_TOLERANCE && it.isFinite() && it > 0.0 }
}
