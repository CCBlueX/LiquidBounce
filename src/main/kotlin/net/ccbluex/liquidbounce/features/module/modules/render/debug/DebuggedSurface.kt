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
package net.ccbluex.liquidbounce.features.module.modules.render.debug

import net.ccbluex.liquidbounce.render.WorldRenderEnvironment
import net.ccbluex.liquidbounce.render.drawBox
import net.ccbluex.liquidbounce.render.drawBoxSide
import net.ccbluex.liquidbounce.render.engine.type.Color4b
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.aiming.data.Surface
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3

class DebuggedView(eyes: Vec3, landing: Vec3, aimed: Vec3, color: Color4b) : DebugCollection(
    listOf(
        DebuggedLineSegment(eyes, landing, color),
        DebuggedLineSegment(landing, aimed, DebugColors.GOAL),
        DebuggedPoint(aimed, DebugColors.GOAL, 0.08),
        DebuggedBox(AABB.ofSize(landing, 0.14, 0.14, 0.14), color.alpha(220), Color4b.WHITE),
    )
)

class DebuggedSurface(private val surface: Surface, eyes: Vec3, view: Rotation, goal: Rotation) : DebuggedGeometry {

    private val inspection = surface.inspect(eyes, view, goal)

    val miss: String?
        get() = inspection.miss

    val description: String
        get() = inspection.description

    private val color = if (inspection.miss == null) DebugColors.MET else DebugColors.MISSED
    private val markers = DebuggedView(eyes, inspection.landing, inspection.aimed, color)

    context(env: WorldRenderEnvironment)
    override fun render() {
        val box = surface.box.move(env.camera.position().reverse())
        env.drawBox(box, color.alpha(45))
        surface.face?.let { env.drawBoxSide(box, it, color.alpha(130), color) }
        markers.render()
    }

}
