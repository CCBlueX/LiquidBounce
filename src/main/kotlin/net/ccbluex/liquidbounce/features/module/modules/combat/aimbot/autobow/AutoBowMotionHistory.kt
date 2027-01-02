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

import net.ccbluex.liquidbounce.utils.entity.serverPosition
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.core.BlockPos
import net.minecraft.tags.BlockTags
import net.minecraft.util.Mth
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.BlockItem
import net.minecraft.world.level.block.WebBlock
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.Vec3
import java.util.UUID
import kotlin.math.abs
import kotlin.math.sqrt

private const val MAX_HISTORY_TICKS = 140
private const val PLACEMENT_TTL_TICKS = 40
internal const val AIR_VERTICAL_DRAG = 0.98
private const val TELEPORT_THRESHOLD_SQR = 9.0

internal class AutoBowMotionSample(
    val tick: Int,
    val pos: Vec3,
    val yRot: Float,
    val xRot: Float,
    val flags: Int,
    val hurtTime: Int,
    val teamColor: Int = -1,
) {
    val onGround: Boolean get() = flags and FLAG_ON_GROUND != 0
    val isSneaking: Boolean get() = flags and FLAG_SNEAKING != 0
    val isSprinting: Boolean get() = flags and FLAG_SPRINTING != 0
    val isUsingItem: Boolean get() = flags and FLAG_USING_ITEM != 0
    val isHoldingBlock: Boolean get() = flags and FLAG_HOLDING_BLOCK != 0
    val isInSlowMedium: Boolean get() = flags and FLAG_SLOW_MEDIUM != 0

    companion object {
        const val FLAG_ON_GROUND = 1
        const val FLAG_SNEAKING = 2
        const val FLAG_SPRINTING = 4
        const val FLAG_USING_ITEM = 8
        const val FLAG_HOLDING_BLOCK = 16
        const val FLAG_SLOW_MEDIUM = 32
    }
}

internal class AutoBowNearestOther(
    val pos: Vec3,
    val dist: Double,
    val vx: Double,
    val vz: Double,
)

internal class AutoBowMotionStats(
    val effectiveAge: Double,
    val accelRatio: Double,
    val straightness: Double,
    val persistence12Num: Double,
    val persistence12Den: Double,
    val jumpCount: Int,
    val reversalCount: Int,
    val stale: Int = 0,
    val recentYDisp4: Double = 0.0,
    val stillTicks: Int = 0,
)

internal class AutoBowMotionContext(
    val avg10Vel: Vec3,
    val meanCenter24: Vec3,
    val nearestOther: AutoBowNearestOther?,
    val confRadius40: Double,
    val airFraction40: Double,
    val historyLength: Int,
    val contextFlags: Int,
) {
    val avg10Vx: Double get() = avg10Vel.x
    val climbRate: Double get() = avg10Vel.y
    val avg10Vz: Double get() = avg10Vel.z
    val meanX24: Double get() = meanCenter24.x
    val meanZ24: Double get() = meanCenter24.z
    val nearestOtherDist: Double get() = nearestOther?.dist ?: 99.0
    val isBridging: Boolean get() = contextFlags and FLAG_BRIDGING != 0
    val isHurt: Boolean get() = contextFlags and FLAG_HURT != 0

    companion object {
        const val FLAG_BRIDGING = 1
        const val FLAG_HURT = 2
    }
}

internal class AutoBowMotionKinematics(
    val pos: Vec3,
    val vel: Vec3,
    val cur: AutoBowMotionSample,
    val omega: Double,
    val dyaw4Abs: Double,
    val stats: AutoBowMotionStats,
    val context: AutoBowMotionContext,
) {
    val vx: Double get() = vel.x
    val vy: Double get() = vel.y
    val vz: Double get() = vel.z
    val yRot: Double get() = cur.yRot.toDouble()
    val xRot: Double get() = cur.xRot.toDouble()
    val onGround: Boolean get() = cur.onGround
    val isSneaking: Boolean get() = cur.isSneaking
    val isSprinting: Boolean get() = cur.isSprinting
    val isUsingItem: Boolean get() = cur.isUsingItem
    val isInSlowMedium: Boolean get() = cur.isInSlowMedium
}

internal class AutoBowMotionHistory {

    private class BlockPlacement(val tick: Int, val pos: BlockPos)

    private val tracks = hashMapOf<UUID, ArrayDeque<AutoBowMotionSample>>()
    private val placements = ArrayDeque<BlockPlacement>()

    fun record(level: ClientLevel, tick: Int) {
        val active = hashSetOf<UUID>()
        for (entity in level.players()) {
            active.add(entity.uuid)
            recordPlayer(level, entity, tick)
        }
        tracks.keys.retainAll(active)
        while (placements.isNotEmpty() && tick - placements.first().tick > PLACEMENT_TTL_TICKS) {
            placements.removeFirst()
        }
    }

    @Suppress("DEPRECATION")
    fun onBlockChange(pos: BlockPos, oldState: BlockState, newState: BlockState, tick: Int) {
        val wasEmpty = oldState.isAir || oldState.liquid()
        val nowSolid = !newState.isAir && !newState.liquid()
        if (wasEmpty && nowSolid) {
            placements.addLast(BlockPlacement(tick, pos.immutable()))
        }
    }

    fun isHovering(id: UUID): Boolean {
        val deque = tracks[id] ?: return false
        if (deque.size < 15) {
            return false
        }
        var minY = Double.POSITIVE_INFINITY
        var maxY = Double.NEGATIVE_INFINITY
        val start = deque.size - 15
        for (i in start until deque.size) {
            val sample = deque[i]
            if (sample.onGround) {
                return false
            }
            if (sample.pos.y < minY) minY = sample.pos.y
            if (sample.pos.y > maxY) maxY = sample.pos.y
        }
        return maxY - minY < 0.5
    }

    fun isFreshPacket(id: UUID, currentTick: Int): Boolean {
        val deque = tracks[id] ?: return false
        if (deque.size < 2) {
            return true
        }
        val cur = deque.last()
        val prev = deque[deque.size - 2]
        if (cur.pos.distanceToSqr(prev.pos) > 1.0E-10) {
            return true
        }
        var stale = 0
        for (i in deque.size - 2 downTo maxOf(0, deque.size - 6)) {
            if (cur.pos.distanceToSqr(deque[i].pos) > 1.0E-10) {
                break
            }
            stale = currentTick - deque[i].tick
        }
        return stale >= 4
    }

    fun kinematics(id: UUID, shooterId: UUID, currentTick: Int): AutoBowMotionKinematics? {
        val deque = tracks[id] ?: return null
        if (deque.size < 2) {
            return null
        }
        val cur = deque.last()
        val changes = AutoBowMotionVelocity.collectPacketChanges(deque)
        val velocity = AutoBowMotionVelocity.estimateVelocity(changes, cur)
        val (omega, dyaw4Abs) = AutoBowMotionVelocity.estimateYawMotion(deque)
        val (num12, den12) = AutoBowMotionMetrics.estimateActivePersistence(deque)
        val (avg10Vx, avg10Vz) = AutoBowMotionVelocity.estimateAverageVelocity(deque, velocity.vx, velocity.vz)
        val (meanX24, meanZ24) = AutoBowMotionMetrics.estimateWindowCenter(deque, 24)
        val placedNear = hasRecentPlacementNear(cur.pos, currentTick)
        val bridging = (cur.isSneaking || placedNear) && (cur.isHoldingBlock || placedNear)
        var ctxFlags = 0
        if (bridging) ctxFlags = ctxFlags or AutoBowMotionContext.FLAG_BRIDGING
        if (cur.hurtTime >= 7) ctxFlags = ctxFlags or AutoBowMotionContext.FLAG_HURT

        val y4 = deque[maxOf(0, deque.size - 5)].pos.y
        val stats = AutoBowMotionStats(
            effectiveAge = velocity.effectiveAge,
            accelRatio = velocity.accelRatio,
            straightness = AutoBowMotionMetrics.estimateStraightness(deque),
            persistence12Num = num12,
            persistence12Den = den12,
            jumpCount = AutoBowMotionMetrics.countRecentJumps(deque),
            reversalCount = AutoBowMotionMetrics.countRecentReversals(changes),
            stale = velocity.stale,
            recentYDisp4 = abs(cur.pos.y - y4),
            stillTicks = AutoBowMotionMetrics.countStillTicks(deque),
        )
        val context = AutoBowMotionContext(
            avg10Vel = Vec3(avg10Vx, AutoBowMotionMetrics.estimateClimbRate(deque), avg10Vz),
            meanCenter24 = Vec3(meanX24, 0.0, meanZ24),
            nearestOther = nearestOtherPlayer(id, shooterId, cur.teamColor, cur.pos),
            confRadius40 = AutoBowMotionMetrics.estimateConfinementRadius(deque),
            airFraction40 = AutoBowMotionMetrics.estimateAirFraction(deque),
            historyLength = deque.size,
            contextFlags = ctxFlags,
        )
        return AutoBowMotionKinematics(
            pos = cur.pos,
            vel = Vec3(velocity.vx, velocity.vy, velocity.vz),
            cur = cur,
            omega = omega,
            dyaw4Abs = dyaw4Abs,
            stats = stats,
            context = context,
        )
    }

    fun clear() {
        tracks.clear()
        placements.clear()
    }

    private fun recordPlayer(level: ClientLevel, entity: Player, tick: Int) {
        val deque = tracks.getOrPut(entity.uuid) { ArrayDeque(MAX_HISTORY_TICKS) }
        val pos = entity.serverPosition
        val prev = deque.lastOrNull()
        if (prev != null && prev.pos.distanceToSqr(pos) > TELEPORT_THRESHOLD_SQR) {
            deque.clear()
        }
        val rawYRot = if (entity.lerpHeadSteps > 0) entity.lerpYHeadRot.toFloat() else entity.yHeadRot
        val rawXRot = entity.interpolation.target()?.xRot() ?: entity.xRot
        deque.addLast(
            AutoBowMotionSample(
                tick = tick,
                pos = pos,
                yRot = Mth.wrapDegrees(rawYRot),
                xRot = rawXRot,
                flags = sampleFlags(level, entity, pos),
                hurtTime = entity.hurtTime,
                teamColor = AutoBowMotionMetrics.playerTeamColor(entity),
            )
        )
        if (deque.size > MAX_HISTORY_TICKS) {
            deque.removeFirst()
        }
    }

    private fun sampleFlags(level: ClientLevel, entity: Player, pos: Vec3): Int {
        val holdingBlock = entity.mainHandItem.item is BlockItem || entity.offhandItem.item is BlockItem
        val feetState = level.getBlockState(BlockPos.containing(pos))
        val slowMedium = entity.isInWater || !feetState.fluidState.isEmpty ||
            feetState.`is`(BlockTags.CLIMBABLE) || feetState.block is WebBlock
        var flags = 0
        if (entity.onGround()) flags = flags or AutoBowMotionSample.FLAG_ON_GROUND
        if (entity.isShiftKeyDown) flags = flags or AutoBowMotionSample.FLAG_SNEAKING
        if (entity.isSprinting) flags = flags or AutoBowMotionSample.FLAG_SPRINTING
        if (entity.isUsingItem) flags = flags or AutoBowMotionSample.FLAG_USING_ITEM
        if (holdingBlock) flags = flags or AutoBowMotionSample.FLAG_HOLDING_BLOCK
        if (slowMedium) flags = flags or AutoBowMotionSample.FLAG_SLOW_MEDIUM
        return flags
    }

    private fun nearestOtherPlayer(
        targetId: UUID,
        shooterId: UUID,
        targetTeamColor: Int,
        pos: Vec3,
    ): AutoBowNearestOther? {
        var bestSqr = Double.POSITIVE_INFINITY
        var bestDeque: ArrayDeque<AutoBowMotionSample>? = null
        for ((otherId, otherDeque) in tracks) {
            if (otherId == targetId || otherId == shooterId) {
                continue
            }
            val last = otherDeque.lastOrNull() ?: continue
            val sameTeam = targetTeamColor != -1 && last.teamColor == targetTeamColor
            if (sameTeam || abs(last.pos.y - pos.y) > 4.0) {
                continue
            }
            val dSqr = last.pos.distanceToSqr(pos)
            if (dSqr < bestSqr) {
                bestSqr = dSqr
                bestDeque = otherDeque
            }
        }
        val deque = bestDeque ?: return null
        val last = deque.last()
        val (ovx, ovz) = AutoBowMotionVelocity.estimateRecentHorizontalVelocity(deque)
        return AutoBowNearestOther(pos = last.pos, dist = sqrt(bestSqr), vx = ovx, vz = ovz)
    }

    private fun hasRecentPlacementNear(pos: Vec3, tick: Int): Boolean {
        for (p in placements) {
            if (tick - p.tick > 16) {
                continue
            }
            val dx = p.pos.x + 0.5 - pos.x
            val dz = p.pos.z + 0.5 - pos.z
            val dy = p.pos.y - pos.y
            if (dx * dx + dz * dz <= 20.25 && dy in -2.5..1.5) {
                return true
            }
        }
        return false
    }
}
