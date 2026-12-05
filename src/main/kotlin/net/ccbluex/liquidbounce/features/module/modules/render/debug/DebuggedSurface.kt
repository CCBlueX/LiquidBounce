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
import net.ccbluex.liquidbounce.utils.aiming.projectiles.ProjectileSurface
import net.ccbluex.liquidbounce.utils.math.fma
import net.ccbluex.liquidbounce.utils.raytracing.hasLineOfSight
import net.minecraft.core.BlockPos
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.Vec3
import java.util.Locale
import kotlin.math.max

class DebuggedView(eyes: Vec3, landing: Vec3, aimed: Vec3, color: Color4b) : DebugCollection(
    listOf(
        DebuggedLineSegment(eyes, landing, color),
        DebuggedLineSegment(landing, aimed, DebugColors.GOAL),
        DebuggedPoint(aimed, DebugColors.GOAL, 0.08),
        DebuggedBox(AABB.ofSize(landing, 0.14, 0.14, 0.14), color.alpha(220), Color4b.WHITE),
    )
)

class DebuggedSurface(private val surface: Surface, eyes: Vec3, view: Rotation, goal: Rotation) : DebuggedGeometry {

    val miss: String?

    val description = buildString {
        append(if (surface is ProjectileSurface) "projectile target" else "box")
        surface.face?.let { append(", face ").append(it) }
        if (surface.reach < Double.MAX_VALUE) {
            append(", reach %.2f".format(Locale.ROOT, surface.reach))
        }
        append(if (surface.throughWalls) ", through walls" else ", line of sight")
    }

    private val color: Color4b
    private val markers: DebuggedView

    init {
        val box = surface.box
        val isStraight = surface !is ProjectileSurface && !box.contains(eyes)
        val hit = if (isStraight) surface.clip(eyes, view) else null
        miss = when {
            surface is ProjectileSurface -> "projectile misses".takeUnless { surface.isHitBy(eyes, view) }
            box.contains(eyes) -> "eyes inside the box".takeIf { surface.face != null }
            hit == null -> "beside the surface"
            eyes.distanceTo(hit.location) > surface.reach ->
                "out of reach, %.2f of %.2f blocks".format(Locale.ROOT, eyes.distanceTo(hit.location), surface.reach)
            surface.face != null && hit.direction != surface.face -> "on face ${hit.direction}, not ${surface.face}"
            !surface.throughWalls && !hasLineOfSight(eyes, hit.location.fma(-1e-3, view.viewVector)) -> "behind a wall"
            else -> null
        }
        color = if (miss == null) DebugColors.MET else DebugColors.MISSED

        val aimed = (if (isStraight) surface.clip(eyes, goal)?.location else null)
            ?: eyes.fma(max(eyes.distanceTo(box.center), 1.0), goal.viewVector)
        val landing = hit?.location ?: eyes.fma(eyes.distanceTo(aimed), view.viewVector)
        markers = DebuggedView(eyes, landing, aimed, color)
    }

    context(env: WorldRenderEnvironment)
    override fun render() {
        val box = surface.box.move(env.camera.position().reverse())
        env.drawBox(box, color.alpha(45))
        surface.face?.let { env.drawBoxSide(box, it, color.alpha(130), color) }
        markers.render()
    }

}

private fun Surface.clip(eyes: Vec3, rotation: Rotation): BlockHitResult? {
    val length = eyes.distanceTo(box.center) + box.xsize + box.ysize + box.zsize
    return AABB.clip(listOf(box), eyes, eyes.fma(length, rotation.viewVector), BlockPos.ZERO)
}
