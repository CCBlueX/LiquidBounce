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
import net.ccbluex.liquidbounce.utils.inventory.EquipmentSlotChoice
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.core.BlockPos
import net.minecraft.tags.BlockTags
import net.minecraft.util.Mth
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.item.BlockItem
import net.minecraft.world.level.block.WebBlock
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.Vec3
import java.util.UUID
import kotlin.math.abs
import kotlin.math.hypot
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

    private class VelocityEstimate(
        val vx: Double,
        val vy: Double,
        val vz: Double,
        val effectiveAge: Double,
        val accelRatio: Double,
        val stale: Int,
    )

    private val tracks = hashMapOf<UUID, ArrayDeque<AutoBowMotionSample>>()
    private val placements = ArrayDeque<BlockPlacement>()

    fun record(level: ClientLevel, tick: Int) {
        val active = hashSetOf<UUID>()
        for (entity in level.players()) {
            active.add(entity.uuid)
            val deque = tracks.getOrPut(entity.uuid) { ArrayDeque(MAX_HISTORY_TICKS) }
            val pos = entity.serverPosition
            val prev = deque.lastOrNull()
            if (prev != null && prev.pos.distanceToSqr(pos) > TELEPORT_THRESHOLD_SQR) {
                deque.clear()
            }
            val rawYRot = if (entity.lerpHeadSteps > 0) entity.lerpYHeadRot.toFloat() else entity.yHeadRot
            val rawXRot = entity.interpolation.target()?.xRot() ?: entity.xRot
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
            val teamColor = playerTeamColor(entity)
            deque.addLast(
                AutoBowMotionSample(
                    tick = tick,
                    pos = pos,
                    yRot = Mth.wrapDegrees(rawYRot),
                    xRot = rawXRot,
                    flags = flags,
                    hurtTime = entity.hurtTime,
                    teamColor = teamColor,
                )
            )
            if (deque.size > MAX_HISTORY_TICKS) {
                deque.removeFirst()
            }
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
        val changes = collectPacketChanges(deque)
        val velocity = estimateVelocity(changes, cur)
        val (omega, dyaw4Abs) = estimateYawMotion(deque)
        val (num12, den12) = estimateActivePersistence(deque)
        val (avg10Vx, avg10Vz) = estimateAverageVelocity(deque, velocity.vx, velocity.vz)
        val (meanX24, meanZ24) = estimateWindowCenter(deque, 24)
        val placedNear = hasRecentPlacementNear(cur.pos, currentTick)
        val bridging = (cur.isSneaking || placedNear) && (cur.isHoldingBlock || placedNear)
        var ctxFlags = 0
        if (bridging) ctxFlags = ctxFlags or AutoBowMotionContext.FLAG_BRIDGING
        if (cur.hurtTime >= 7) ctxFlags = ctxFlags or AutoBowMotionContext.FLAG_HURT

        val y4 = deque[maxOf(0, deque.size - 5)].pos.y
        val stats = AutoBowMotionStats(
            effectiveAge = velocity.effectiveAge,
            accelRatio = velocity.accelRatio,
            straightness = estimateStraightness(deque),
            persistence12Num = num12,
            persistence12Den = den12,
            jumpCount = countRecentJumps(deque),
            reversalCount = countRecentReversals(changes),
            stale = velocity.stale,
            recentYDisp4 = abs(cur.pos.y - y4),
            stillTicks = countStillTicks(deque),
        )
        val context = AutoBowMotionContext(
            avg10Vel = Vec3(avg10Vx, estimateClimbRate(deque), avg10Vz),
            meanCenter24 = Vec3(meanX24, 0.0, meanZ24),
            nearestOther = nearestOtherPlayer(id, shooterId, cur.teamColor, cur.pos),
            confRadius40 = estimateConfinementRadius(deque),
            airFraction40 = estimateAirFraction(deque),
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

    private fun collectPacketChanges(deque: ArrayDeque<AutoBowMotionSample>): List<AutoBowMotionSample> {
        val start = maxOf(0, deque.size - 120)
        val changes = ArrayList<AutoBowMotionSample>(64)
        var last = deque[start]
        changes.add(last)
        for (i in start + 1 until deque.size) {
            val sample = deque[i]
            if (sample.pos.distanceToSqr(last.pos) > 1.0E-10) {
                changes.add(sample)
                last = sample
            }
        }
        return changes
    }

    private fun estimateVelocity(
        changes: List<AutoBowMotionSample>,
        cur: AutoBowMotionSample,
    ): VelocityEstimate {
        val stale = cur.tick - changes.last().tick
        if (changes.size < 2 || stale >= 4) {
            return VelocityEstimate(vx = 0.0, vy = 0.0, vz = 0.0, effectiveAge = 0.0, accelRatio = 1.0, stale = stale)
        }
        val r1 = changes[changes.lastIndex]
        val r0 = changes[changes.lastIndex - 1]
        val dt1 = maxOf(1, r1.tick - r0.tick)
        if (dt1 > 6) {
            return VelocityEstimate(vx = 0.0, vy = 0.0, vz = 0.0, effectiveAge = 0.0, accelRatio = 1.0, stale = stale)
        }
        val vx1 = (r1.pos.x - r0.pos.x) / dt1
        val vz1 = (r1.pos.z - r0.pos.z) / dt1
        val vy = reconstructVerticalVelocity(changes, cur.onGround)
        val (vxPrev, vzPrev) = previousHorizontalVelocity(changes, vx1, vz1)
        val s1 = hypot(vx1, vz1)
        val sp = hypot(vxPrev, vzPrev)
        val accelRatio = if (sp > 0.04) s1 / sp else 1.0
        val aligned = s1 > 0.03 && sp > 0.03 && (vx1 * vxPrev + vz1 * vzPrev) / (s1 * sp) > 0.90
        var vx = if (aligned) 0.72 * vx1 + 0.28 * vxPrev else vx1
        var vz = if (aligned) 0.72 * vz1 + 0.28 * vzPrev else vz1
        val age = when (stale) {
            0 -> 0.0
            1 -> 1.0
            2 -> {
                vx *= 0.55
                vz *= 0.55
                1.0
            }
            else -> {
                vx *= 0.18
                vz *= 0.18
                0.5
            }
        }
        return VelocityEstimate(vx = vx, vy = vy, vz = vz, effectiveAge = age, accelRatio = accelRatio, stale = stale)
    }

    private fun previousHorizontalVelocity(
        changes: List<AutoBowMotionSample>,
        fallbackX: Double,
        fallbackZ: Double,
    ): Pair<Double, Double> {
        if (changes.size < 3) {
            return fallbackX to fallbackZ
        }
        val r0 = changes[changes.lastIndex - 1]
        val rm = changes[changes.lastIndex - 2]
        val dtm = maxOf(1, r0.tick - rm.tick)
        if (dtm > 4) {
            return fallbackX to fallbackZ
        }
        return (r0.pos.x - rm.pos.x) / dtm to (r0.pos.z - rm.pos.z) / dtm
    }

    private fun reconstructVerticalVelocity(
        changes: List<AutoBowMotionSample>,
        onGround: Boolean,
    ): Double {
        val r1 = changes[changes.lastIndex]
        val r0 = changes[changes.lastIndex - 1]
        val dt1 = maxOf(1, r1.tick - r0.tick)
        val dy = r1.pos.y - r0.pos.y
        if (onGround && abs(dy) < 0.04) {
            return 0.0
        }
        val dyPrev = if (changes.size >= 3) r0.pos.y - changes[changes.lastIndex - 2].pos.y else 0.0
        val jump = LivingEntity.BASE_JUMP_POWER.toDouble()
        val gravity = LivingEntity.DEFAULT_BASE_GRAVITY
        val afterOne = (jump - gravity) * AIR_VERTICAL_DRAG
        val afterTwo = (afterOne - gravity) * AIR_VERTICAL_DRAG

        if (dyPrev <= 0.04 && dy > 0.22) {
            return when (dt1) {
                1 -> (dy - gravity) * AIR_VERTICAL_DRAG
                2 -> if (abs(dy - jump) < abs(dy - (jump + afterOne))) afterOne else afterTwo
                3 -> when {
                    dy < 0.58 -> afterOne
                    dy < 0.88 -> afterTwo
                    else -> (afterTwo - gravity) * AIR_VERTICAL_DRAG
                }
                else -> dy / dt1
            }
        }
        return invertFreeFall(dy, dt1, gravity)
    }

    private fun invertFreeFall(dy: Double, dt: Int, gravity: Double): Double = when (dt) {
        1 -> (dy - gravity) * AIR_VERTICAL_DRAG
        2 -> {
            val va = (dy + gravity * AIR_VERTICAL_DRAG) / (1.0 + AIR_VERTICAL_DRAG)
            val vb = (va - gravity) * AIR_VERTICAL_DRAG
            (vb - gravity) * AIR_VERTICAL_DRAG
        }
        3 -> {
            val d2 = AIR_VERTICAL_DRAG * AIR_VERTICAL_DRAG
            val va = (dy + gravity * (AIR_VERTICAL_DRAG + AIR_VERTICAL_DRAG + d2)) / (1.0 + AIR_VERTICAL_DRAG + d2)
            val v1 = (va - gravity) * AIR_VERTICAL_DRAG
            val v2 = (v1 - gravity) * AIR_VERTICAL_DRAG
            (v2 - gravity) * AIR_VERTICAL_DRAG
        }
        else -> dy / dt
    }

    private fun estimateYawMotion(deque: ArrayDeque<AutoBowMotionSample>): Pair<Double, Double> {
        val last = deque.last()
        val i4 = maxOf(0, deque.size - 5)
        val i2 = maxOf(0, deque.size - 3)
        val d4 = Mth.wrapDegrees(last.yRot - deque[i4].yRot).toDouble()
        val d2 = Mth.wrapDegrees(last.yRot - deque[i2].yRot).toDouble()
        val dt4 = maxOf(1, last.tick - deque[i4].tick)
        val dt2 = maxOf(1, last.tick - deque[i2].tick)
        return (0.5 * (d4 / dt4) + 0.5 * (d2 / dt2)) to abs(d4)
    }

    private fun estimateAverageVelocity(
        deque: ArrayDeque<AutoBowMotionSample>,
        fallbackX: Double,
        fallbackZ: Double,
    ): Pair<Double, Double> {
        if (deque.size < 11) {
            return fallbackX to fallbackZ
        }
        val first = deque[deque.size - 11]
        val last = deque.last()
        val dt = maxOf(1, last.tick - first.tick)
        return (last.pos.x - first.pos.x) / dt to (last.pos.z - first.pos.z) / dt
    }

    private fun estimateWindowCenter(deque: ArrayDeque<AutoBowMotionSample>, window: Int): Pair<Double, Double> {
        val count = minOf(deque.size, window)
        val start = deque.size - count
        var sx = 0.0
        var sz = 0.0
        for (i in start until deque.size) {
            sx += deque[i].pos.x
            sz += deque[i].pos.z
        }
        return sx / count to sz / count
    }

    private fun estimateConfinementRadius(deque: ArrayDeque<AutoBowMotionSample>): Double {
        if (deque.size < 25) {
            return 99.0
        }
        val count = minOf(deque.size, 40)
        val start = deque.size - count
        val (mx, mz) = estimateWindowCenter(deque, count)
        var maxDist = 0.0
        for (i in start until deque.size) {
            val p = deque[i].pos
            val d = hypot(p.x - mx, p.z - mz)
            if (d > maxDist) {
                maxDist = d
            }
        }
        return maxDist
    }

    private fun estimateAirFraction(deque: ArrayDeque<AutoBowMotionSample>): Double {
        val count = minOf(deque.size, 40)
        if (count == 0) {
            return 0.0
        }
        val start = deque.size - count
        var airCount = 0
        for (i in start until deque.size) {
            if (!deque[i].onGround) {
                airCount++
            }
        }
        return airCount.toDouble() / count
    }

    private fun estimateClimbRate(deque: ArrayDeque<AutoBowMotionSample>): Double {
        if (deque.size < 12) {
            return 0.0
        }
        val first = deque[deque.size - 12]
        val last = deque.last()
        val dt = maxOf(1, last.tick - first.tick)
        return (last.pos.y - first.pos.y) / dt
    }

    private fun estimateStraightness(deque: ArrayDeque<AutoBowMotionSample>): Double {
        if (deque.size < 11) {
            return 1.0
        }
        val start = deque.size - 11
        var pathLen = 0.0
        for (i in start + 1 until deque.size) {
            val a = deque[i - 1].pos
            val b = deque[i].pos
            pathLen += hypot(b.x - a.x, b.z - a.z)
        }
        if (pathLen <= 0.3) {
            return 1.0
        }
        val first = deque[start].pos
        val last = deque.last().pos
        return (hypot(last.x - first.x, last.z - first.z) / pathLen).coerceIn(0.0, 1.0)
    }

    private fun estimateActivePersistence(deque: ArrayDeque<AutoBowMotionSample>): Pair<Double, Double> {
        if (deque.size < 20) {
            return 0.0 to 0.0
        }
        val start = maxOf(0, deque.size - 100)
        val stride = 2
        val count = (deque.size - 1 - start) / stride + 1
        if (count < 9) {
            return 0.0 to 0.0
        }
        var num = 0.0
        var den = 0.0
        val horizonSteps = 6
        for (i in 1 until count - horizonSteps) {
            val prevPos = deque[start + (i - 1) * stride].pos
            val curPos = deque[start + i * stride].pos
            val futPos = deque[start + (i + horizonSteps) * stride].pos
            val vx = (curPos.x - prevPos.x) * 0.5
            val vz = (curPos.z - prevPos.z) * 0.5
            val spd = hypot(vx, vz)
            val dx = futPos.x - curPos.x
            val dz = futPos.z - curPos.z
            if (spd !in 0.10..0.65 || hypot(dx, dz) > 10.0) {
                continue
            }
            val gx = vx * 12.0
            val gz = vz * 12.0
            num += dx * gx + dz * gz
            den += gx * gx + gz * gz
        }
        return num to den
    }

    private fun playerTeamColor(entity: LivingEntity): Int =
        EquipmentSlotChoice.HEAD.getArmorColor(entity)
            ?: EquipmentSlotChoice.CHEST.getArmorColor(entity)
            ?: EquipmentSlotChoice.LEGS.getArmorColor(entity)
            ?: EquipmentSlotChoice.FEET.getArmorColor(entity)
            ?: -1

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
        val (ovx, ovz) = estimateRecentHorizontalVelocity(deque)
        return AutoBowNearestOther(pos = last.pos, dist = sqrt(bestSqr), vx = ovx, vz = ovz)
    }

    private fun estimateRecentHorizontalVelocity(deque: ArrayDeque<AutoBowMotionSample>): Pair<Double, Double> {
        if (deque.size < 2) {
            return 0.0 to 0.0
        }
        val last = deque.last()
        val prevIdx = maxOf(0, deque.size - 4)
        val prev = deque[prevIdx]
        val dt = last.tick - prev.tick
        if (dt !in 1..6) {
            return 0.0 to 0.0
        }
        val vx = (last.pos.x - prev.pos.x) / dt
        val vz = (last.pos.z - prev.pos.z) / dt
        return if (hypot(vx, vz) < 0.7) vx to vz else 0.0 to 0.0
    }

    private fun countStillTicks(deque: ArrayDeque<AutoBowMotionSample>): Int {
        val last = deque.last()
        var still = 0
        for (i in deque.size - 2 downTo maxOf(0, deque.size - 45)) {
            val sample = deque[i]
            val horiz = hypot(sample.pos.x - last.pos.x, sample.pos.z - last.pos.z)
            if (horiz > 0.03 || abs(sample.pos.y - last.pos.y) > 0.05) {
                break
            }
            still = last.tick - sample.tick
        }
        return still
    }

    private fun countRecentJumps(deque: ArrayDeque<AutoBowMotionSample>): Int {
        if (deque.size < 16) {
            return 0
        }
        val start = maxOf(2, deque.size - 36)
        var jumps = 0
        for (i in start until deque.size) {
            val dy = deque[i].pos.y - deque[i - 1].pos.y
            val dyPrev = deque[i - 1].pos.y - deque[i - 2].pos.y
            if (dy > 0.22 && dyPrev <= 0.06) {
                jumps++
            }
        }
        return jumps
    }

    private fun countRecentReversals(changes: List<AutoBowMotionSample>): Int {
        if (changes.size < 5) {
            return 0
        }
        val start = maxOf(1, changes.size - 10)
        var prevDx = 0.0
        var prevDz = 0.0
        var reversals = 0
        for (i in start until changes.size) {
            val dx = changes[i].pos.x - changes[i - 1].pos.x
            val dz = changes[i].pos.z - changes[i - 1].pos.z
            if (hypot(dx, dz) > 0.06) {
                if (hypot(prevDx, prevDz) > 0.06 && dx * prevDx + dz * prevDz < 0.0) {
                    reversals++
                }
                prevDx = dx
                prevDz = dz
            }
        }
        return reversals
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
