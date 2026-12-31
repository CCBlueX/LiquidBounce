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
package net.ccbluex.liquidbounce.features.module.modules.combat.tpaura

import net.ccbluex.agent.math.AABB as AgentAABB
import net.ccbluex.agent.math.BlockPos
import net.ccbluex.agent.math.Vec3 as AgentVec3
import net.ccbluex.agent.pathfinder.terrain.Terrain
import net.ccbluex.agent.v26_3.toAgent
import net.ccbluex.agent.v26_3.toMinecraft
import net.ccbluex.liquidbounce.config.types.group.ToggleableValueGroup
import net.ccbluex.liquidbounce.event.EventListener
import net.ccbluex.liquidbounce.event.events.WorldRenderEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.render.drawBox
import net.ccbluex.liquidbounce.render.engine.type.Color4b
import net.ccbluex.liquidbounce.render.renderEnvironment
import net.ccbluex.liquidbounce.render.withPositionRelativeToCamera
import net.ccbluex.liquidbounce.utils.entity.ping
import net.ccbluex.liquidbounce.utils.kotlin.nearestFirstChain
import net.minecraft.SharedConstants
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

private const val MIN_VELOCITY_SQ = 1.0E-4
private const val SHARP_TURN = 0.35

internal class TpAuraPrediction(parent: EventListener) : ToggleableValueGroup(parent, "Prediction", true) {

    val maxLead by int("MaxLead", 5, 1..10, "ticks")
    val spray = tree(Spray(this))

    private data class Sample(val tick: Int, val pos: AgentVec3)
    private val samples = ArrayDeque<Sample>()
    private var trackedId = -1
    private var currentTick = -1

    fun sample(entity: LivingEntity, tick: Int) {
        currentTick = tick
        if (trackedId != entity.id) {
            trackedId = entity.id
            samples.clear()
        }
        val last = samples.lastOrNull()
        if (last != null && tick - last.tick > 1) {
            samples.clear()
        }
        if (samples.isEmpty() || samples.last().tick != tick) {
            samples.addLast(Sample(tick, entity.position().toAgent()))
            while (samples.size > 8) {
                samples.removeFirst()
            }
        }
    }

    fun clear() {
        trackedId = -1
        samples.clear()
        spray.clearPreview()
    }

    fun leadTicks(flightAvg: Double): Double =
        if (!enabled) 0.0 else flightAvg.coerceIn(1.0, maxLead.toDouble())

    fun isTargetMoving(): Boolean =
        samples.lastOrNull()?.tick == currentTick && (velocity()?.lengthSqr() ?: 0.0) > MIN_VELOCITY_SQ

    fun predictedBox(target: LivingEntity, lead: Double): AABB {
        if (lead <= 0.0 || target.id != trackedId) return target.boundingBox
        if (samples.lastOrNull()?.tick != currentTick) return target.boundingBox
        val velocity = velocity() ?: return target.boundingBox
        if (velocity.lengthSqr() < MIN_VELOCITY_SQ) return target.boundingBox

        val travel = lead + player.ping.toDouble() / SharedConstants.MILLIS_PER_TICK
        val omega = turnRate()
        val offset = if (abs(omega) > SHARP_TURN) {
            velocity.scale(travel)
        } else {
            val turn = (omega * travel * 0.45).coerceIn(-0.7, 0.7)
            velocity.yRot((-turn).toFloat()).scale(travel)
        }
        return target.boundingBox.move(offset.toMinecraft())
    }

    fun probePositions(terrain: Terrain, target: LivingEntity, from: AgentVec3): List<AgentVec3> {
        val count = spray.maxProbes
        val speed = velocity()?.length() ?: 0.0
        val span = spray.probeSpan.toDouble()
        val steps = if (speed * speed < MIN_VELOCITY_SQ) {
            1
        } else {
            min(max(1, ceil(speed * span / 5.4).toInt()), max(1, count / 2))
        }
        val leadStart = spray.probeLeadStart.toDouble()

        val candidates = ArrayList<AgentVec3>(count * 2)
        for (step in 0..steps) {
            val lead = leadStart + span * step / steps
            val point = predictedBox(target, lead).center
            addProbe(candidates, terrain, point)
            addProbe(candidates, terrain, point.add(0.0, 1.0, 0.0))
        }

        val positions = ArrayList<AgentVec3>(count)
        val seen = HashSet<BlockPos>()
        for (feet in candidates) {
            if (!seen.add(BlockPos.containing(feet))) continue
            positions += feet
            if (positions.size >= count) break
        }
        val chain = ArrayList<AgentVec3>(positions.size)
        var cursor = from
        for (feet in positions.nearestFirstChain(from, { it }, AgentVec3::distanceToSqr)) {
            if (!terrain.sweep(cursor, feet)) continue
            chain += feet
            cursor = feet
        }
        while (chain.isNotEmpty() && !terrain.sweep(chain.last(), from)) {
            chain.removeAt(chain.lastIndex)
        }
        return chain
    }

    private fun runStart(): Int {
        var start = samples.size - 1
        while (start > 0 && samples[start].tick - samples[start - 1].tick == 1) {
            start--
        }
        return start
    }

    private fun velocity(): AgentVec3? {
        if (samples.lastOrNull()?.tick != currentTick || samples.size < 2) return null
        val start = runStart()
        val size = samples.size - start
        if (size < 2) return null

        val lastIdx = samples.size - 1
        if (size >= 3 && isSharpCorner(lastIdx)) {
            return samples[lastIdx].pos.subtract(samples[lastIdx - 1].pos)
        }

        val last = samples[lastIdx]
        var origin = samples[start]
        for (i in start until lastIdx) {
            if (last.tick - samples[i].tick >= 3) {
                origin = samples[i]
                break
            }
        }
        val elapsed = (last.tick - origin.tick).toDouble()
        return if (elapsed < 1.0) null else last.pos.subtract(origin.pos).scale(1.0 / elapsed)
    }

    private fun turnRate(): Double {
        if (samples.size < 3 || samples.size - runStart() < 3) return 0.0
        val lastIdx = samples.size - 1
        val newer = samples[lastIdx].pos.subtract(samples[lastIdx - 1].pos)
        val older = samples[lastIdx - 1].pos.subtract(samples[lastIdx - 2].pos)
        if (newer.lengthSqr() < MIN_VELOCITY_SQ || older.lengthSqr() < MIN_VELOCITY_SQ) return 0.0
        return atan2(older.x * newer.z - older.z * newer.x, older.x * newer.x + older.z * newer.z)
    }

    private fun isSharpCorner(lastIdx: Int): Boolean {
        val last = samples[lastIdx].pos.subtract(samples[lastIdx - 1].pos)
        val before = samples[lastIdx - 1].pos.subtract(samples[lastIdx - 2].pos)
        if (last.lengthSqr() < MIN_VELOCITY_SQ || before.lengthSqr() < MIN_VELOCITY_SQ) return false
        val angle = atan2(before.x * last.z - before.z * last.x, before.x * last.x + before.z * last.z)
        return abs(angle) > SHARP_TURN
    }

    private fun addProbe(positions: MutableList<AgentVec3>, terrain: Terrain, point: Vec3) {
        val block = BlockPos.containing(point.toAgent())
        terrain.feetAt(block, requireSupport = false)?.let { positions += it }
    }

    internal class Spray(parent: EventListener) : ToggleableValueGroup(parent, "Spray", false) {

        val maxProbes by int("MaxProbes", 8, 2..10, "probes")
        val previewProbes by boolean("PreviewProbes", true)
        val probeSpan by int("ProbeSpan", 4, 2..8, "ticks")
        val probeLeadStart by int("ProbeLeadStart", 0, 0..3, "ticks")

        private var lastBox: AgentAABB? = null
        private var lastPositions: List<AgentVec3> = emptyList()
        private var previewUntil = 0
        private var currentTick = 0

        fun tick(tick: Int) {
            currentTick = tick
        }

        fun showPreview(box: AgentAABB, positions: List<AgentVec3>, tick: Int) {
            lastBox = box
            lastPositions = positions
            previewUntil = tick + 10
        }

        fun clearPreview() {
            lastBox = null
            lastPositions = emptyList()
            previewUntil = 0
        }

        override fun onDisabled() {
            clearPreview()
        }

        @Suppress("unused")
        private val renderHandler = handler<WorldRenderEvent> { event ->
            if (!previewProbes || currentTick > previewUntil) return@handler
            val box = lastBox ?: return@handler
            event.renderEnvironment {
                withPositionRelativeToCamera {
                    drawBox(box.toMinecraft(), PROBE_FILL, PROBE_OUTLINE)
                    for (pos in lastPositions) {
                        drawBox(
                            player.dimensions.makeBoundingBox(pos.toMinecraft()),
                            PROBE_SPOT_FILL,
                            PROBE_SPOT_OUTLINE,
                        )
                    }
                }
            }
        }

        companion object {
            private val PROBE_FILL = Color4b(120, 200, 255, 40)
            private val PROBE_OUTLINE = Color4b(120, 200, 255, 160)
            private val PROBE_SPOT_FILL = Color4b(93, 202, 165, 60)
            private val PROBE_SPOT_OUTLINE = Color4b(93, 202, 165, 200)
        }
    }
}
