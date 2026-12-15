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
package net.ccbluex.liquidbounce.utils.aiming

import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap
import net.ccbluex.liquidbounce.event.EventListener
import net.ccbluex.liquidbounce.features.module.modules.render.debug.DebugColors
import net.ccbluex.liquidbounce.features.module.modules.render.debug.DebuggedSurface
import net.ccbluex.liquidbounce.features.module.modules.render.debug.DebuggedView
import net.ccbluex.liquidbounce.features.module.modules.render.debug.ModuleDebug
import net.ccbluex.liquidbounce.features.module.modules.render.debug.debugGeometry
import net.ccbluex.liquidbounce.features.module.modules.render.debug.debugParameter
import net.ccbluex.liquidbounce.render.engine.type.Color4b
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.aiming.utils.RotationUtil
import net.ccbluex.liquidbounce.utils.client.player
import net.ccbluex.liquidbounce.utils.entity.rotation
import net.ccbluex.liquidbounce.utils.math.fma
import java.util.Locale

internal class RotationDebug(private val owner: EventListener) {

    private class Asked(val target: RotationTarget, val priority: Int, val expiresAt: Long)

    private val asked = Reference2ObjectOpenHashMap<EventListener, Asked>()

    fun clear() {
        asked.clear()
    }

    fun record(provider: EventListener, target: RotationTarget, priority: Int, expiresAt: Long) {
        if (ModuleDebug.running) {
            asked[provider] = Asked(target, priority, expiresAt)
        }
    }

    fun report(
        target: RotationTarget,
        lead: RotationTarget?,
        previousTarget: RotationTarget?,
        view: Rotation,
        tickCount: Long,
    ) {
        if (!ModuleDebug.running) {
            return
        }

        asked.values.removeIf { it.expiresAt < tickCount && it.target !== target }

        val eyes = lead?.eyePosition ?: player.eyePosition
        val goal = lead?.let { aimGoalFor(view, it) }
            ?: aimGoalFor(view, player.rotation, null, null, RotationUtil.gcd.toFloat())
        val asker = asked.reference2ObjectEntrySet().firstOrNull { it.value.target === target }
        val surface = lead?.hitSurface?.let { DebuggedSurface(it, eyes, view, goal.rotation) }
        val isMet = lead?.isMetBy(view)
        val left = view.rotationDeltaTo(goal.rotation).length()

        owner.debugParameter("Owner") { asker?.let { "${it.key.debugName}, priority ${it.value.priority}" } }
        owner.debugParameter("Aim") { target.aim?.name ?: "none, turns at once" }
        owner.debugParameter("State") {
            val ticks = asker?.let { it.value.expiresAt - tickCount } ?: 1
            val isFresh = lead !== previousTarget
            when {
                lead == null -> "returning to camera"
                ticks <= 1 -> if (isFresh) "asked this tick" else "held, last tick"
                isFresh -> "asked this tick, held $ticks ticks"
                else -> "held, $ticks ticks left"
            }
        }
        owner.debugParameter("Target") { lead?.entity }
        owner.debugParameter("Surface") {
            surface?.description ?: lead?.let { "none, rotation within ${it.tolerance}°" } ?: "none"
        }
        owner.debugParameter("View") { view }
        owner.debugParameter("Goal") { goal.rotation }
        owner.debugParameter("Degrees Left") { left }
        owner.debugParameter("Ticks Left") { target.aim?.ticksToReach(view, goal) ?: 0 }
        owner.debugParameter("Due") { lead?.let { it.isDue?.let(::dueTick) ?: "any time" } ?: "none" }
        owner.debugParameter("Met") { isMet ?: "no request" }
        owner.debugParameter("Miss") {
            if (isMet == false) surface?.miss ?: "%.1f° beside the goal".format(Locale.ROOT, left) else "none"
        }
        owner.debugGeometry("View") {
            val color = when (isMet) {
                true -> DebugColors.MET
                false -> DebugColors.MISSED
                null -> Color4b.WHITE
            }
            surface ?: DebuggedView(
                eyes,
                landing = eyes.fma(4.0, view.viewVector),
                aimed = eyes.fma(4.0, goal.rotation.viewVector),
                color,
            )
        }
    }

    private fun dueTick(isDue: (ticks: Int) -> Boolean): String {
        val ticks = runCatching { (0..20).firstOrNull(isDue) }
            .getOrElse { return "unknown, ${it.javaClass.simpleName}" }
        return when (ticks) {
            null -> "not within 20 ticks"
            0 -> "now"
            1 -> "next tick"
            else -> "in $ticks ticks"
        }
    }

}
