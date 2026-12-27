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
package net.ccbluex.liquidbounce.features.module.modules.render

import com.mojang.blaze3d.vertex.VertexConsumer
import net.ccbluex.liquidbounce.config.types.group.ToggleableValueGroup
import net.ccbluex.liquidbounce.event.events.GameTickEvent
import net.ccbluex.liquidbounce.event.events.WorldChangeEvent
import net.ccbluex.liquidbounce.event.events.WorldRenderEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.render.ClientRenderPipelines
import net.ccbluex.liquidbounce.render.WorldRenderEnvironment
import net.ccbluex.liquidbounce.render.addVertex
import net.ccbluex.liquidbounce.render.drawCustomMesh
import net.ccbluex.liquidbounce.render.effect.rendering
import net.ccbluex.liquidbounce.render.renderEnvironment
import net.ccbluex.liquidbounce.render.engine.type.Color4b
import net.ccbluex.liquidbounce.render.utils.rainbow
import net.ccbluex.liquidbounce.render.withPositionRelativeToCamera
import net.minecraft.util.Util
import net.minecraft.world.entity.Entity
import net.minecraft.world.phys.Vec3
import org.joml.Matrix4fc
import java.util.ArrayDeque
import java.util.IdentityHashMap

/**
 * Breadcrumbs module
 *
 * Leaves traces behind players.
 */
object ModuleBreadcrumbs : ClientModule("Breadcrumbs", ModuleCategories.RENDER, aliases = listOf("PlayerTrails")) {

    private val onlyOwn by boolean("OnlyOwn", true)
    private val color by color("Color", Color4b.LIQUID_BOUNCE.alpha(120))
    private val colorRainbow by boolean("Rainbow", false)
    private val height by float("Height", 0.5f, 0f..2f)

    private object TemporaryValueGroup : ToggleableValueGroup(this, "Temporary", true) {
        val alive by int("Alive", 900, 10..10000, "ms")
        val fade by boolean("Fade", true)
    }

    init {
        tree(TemporaryValueGroup)
    }

    private val render = rendering()

    private val trails = IdentityHashMap<Entity, Trail>()

    override fun onDisabled() {
        clear()
    }

    val renderHandler = handler<WorldRenderEvent> { event ->
        if (trails.isEmpty()) {
            return@handler
        }

        val time = Util.getMillis()
        if (TemporaryValueGroup.enabled) {
            trails.values.forEach { it.prune(time) }
        }
        if (trails.values.none { it.positions.size >= 2 }) {
            return@handler
        }

        val color = if (colorRainbow) rainbow() else color
        val lines = height == 0f

        event.renderEnvironment(render) {
            withPositionRelativeToCamera {
                drawCustomMesh(if (lines) {
                    ClientRenderPipelines.lines(noDepthTest = true)
                } else {
                    ClientRenderPipelines.quads(noDepthTest = true)
                }) {
                    val renderData = RenderData(
                        pose = poseStack.last().pose(),
                        bufferBuilder = this,
                        color = shapeColor(color),
                        lines = lines,
                        height = height,
                        time = time,
                    )

                    trails.forEach { (entity, trail) ->
                        trail.render(renderData, entity.getPosition(event.partialTicks))
                    }
                }
            }
        }
    }

    /**
     * Updates all trails.
     */
    @Suppress("unused")
    val updateHandler = handler<GameTickEvent> {
        val time = Util.getMillis()

        if (onlyOwn) {
            updateEntityTrail(time, player)
            trails.keys.removeIf { it !== player }
            return@handler
        }

        val actualPresent = world.players()
        actualPresent.forEach { player -> updateEntityTrail(time, player) }
        trails.keys.removeIf { key ->
            key !in actualPresent || !key.isAlive
        }
    }

    private fun updateEntityTrail(time: Long, entity: Entity) {
        val trail = trails.getOrPut(entity, ::Trail)
        val pos = entity.position()
        if (pos == trail.lastPos) {
            return
        }

        trail.lastPos = pos
        trail.positions.add(TrailPart(pos, time))
    }

    @Suppress("unused")
    private val worldChangeHandler = handler<WorldChangeEvent> {
        clear()
    }

    private fun clear() {
        trails.clear()
    }

    @JvmRecord
    private data class TrailPart(val pos: Vec3, val creationTime: Long)

    private class RenderData(
        val pose: Matrix4fc,
        val bufferBuilder: VertexConsumer,
        val color: Color4b,
        val lines: Boolean,
        val height: Float,
        val time: Long,
    )

    private class Trail {

        val positions = ArrayDeque<TrailPart>()
        var lastPos: Vec3? = null

        fun prune(time: Long) {
            val expirationTime = time - TemporaryValueGroup.alive

            // Remove outdated positions, the positions are ordered by time (ascending)
            while (positions.isNotEmpty() && positions.peekFirst().creationTime < expirationTime) {
                positions.removeFirst()
            }
        }

        fun render(renderData: RenderData, currentPos: Vec3) {
            if (positions.size < 2) {
                return
            }

            val time = renderData.time
            val initialAlpha = renderData.color.a
            val fade = TemporaryValueGroup.enabled && TemporaryValueGroup.fade
            val aliveDuration = TemporaryValueGroup.alive.toFloat()

            fun alphaOf(part: TrailPart) = if (fade) {
                ((1f - (time - part.creationTime).toFloat() / aliveDuration) * initialAlpha).toInt().coerceIn(0, 255)
            } else {
                initialAlpha
            }

            val iterator = positions.iterator()
            val first = iterator.next()
            var previousPos = first.pos
            var previousAlpha = alphaOf(first)

            while (iterator.hasNext()) {
                val part = iterator.next()
                val pos = if (iterator.hasNext()) part.pos else currentPos
                val alpha = alphaOf(part)
                renderData.addSegment(previousPos, previousAlpha, pos, alpha)
                previousPos = pos
                previousAlpha = alpha
            }
        }

        private fun RenderData.addSegment(from: Vec3, fromAlpha: Int, to: Vec3, toAlpha: Int) {
            val red = color.r
            val green = color.g
            val blue = color.b

            with(bufferBuilder) {
                addVertex(pose, to).setColor(red, green, blue, toAlpha)
                addVertex(pose, from).setColor(red, green, blue, fromAlpha)
                if (!lines) {
                    addVertex(pose, from.x, from.y + height, from.z).setColor(red, green, blue, fromAlpha)
                    addVertex(pose, to.x, to.y + height, to.z).setColor(red, green, blue, toAlpha)
                }
            }
        }

    }

}
