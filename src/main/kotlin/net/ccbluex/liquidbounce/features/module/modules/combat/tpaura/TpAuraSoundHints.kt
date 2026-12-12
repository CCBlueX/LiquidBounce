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

import net.ccbluex.liquidbounce.config.types.group.ToggleableValueGroup
import net.ccbluex.liquidbounce.event.EventListener
import net.ccbluex.liquidbounce.utils.client.mc
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.resources.Identifier
import net.minecraft.sounds.SoundSource

internal class TpAuraSoundHint(
    parent: EventListener,
    name: String,
    enabled: Boolean,
    defaultSound: String,
    val priority: Int,
    private val volume: () -> Float,
) : ToggleableValueGroup(parent, name, enabled) {

    val sound = text("Sound", defaultSound).onChanged { playSound(it, volume() / 100f) }

    companion object {
        fun playSound(identifier: String, volume: Float) {
            val id = Identifier.tryParse(identifier) ?: return
            val sound = BuiltInRegistries.SOUND_EVENT.get(id).orElse(null) ?: return
            val level = mc.level ?: return
            val self = mc.player ?: return
            level.playSound(self, self.x, self.y, self.z, sound, SoundSource.MASTER, volume, 1f)
        }
    }
}

internal class TpAuraSoundHints(parent: EventListener) : ToggleableValueGroup(parent, "SoundHints", true) {
    val volume by float("Volume", 60f, 0f..100f, "%")

    val pathFinding = tree(hint("PathFinding", false, "block.enchantment_table.use", 10))
    val teleport = tree(hint("Teleport", false, "entity.enderman.teleport", 20))
    val hitFail = tree(hint("HitFail", true, "entity.villager.trade", 30))
    val routeFail = tree(hint("RouteFail", true, "block.note_block.bass", 35))
    val hitSuccess = tree(hint("HitSuccess", false, "entity.arrow.hit_player", 40))
    val serverSetback = tree(hint("ServerSetback", true, "entity.villager.no", 50))

    private var lastTick = -1
    private var lastPriority = 0

    fun play(hint: TpAuraSoundHint, tick: Int) {
        if (!enabled || !hint.enabled) return
        if (lastTick != tick) {
            lastTick = tick
            lastPriority = 0
        }
        if (hint.priority < lastPriority) return
        lastPriority = hint.priority
        TpAuraSoundHint.playSound(hint.sound.get(), volume / 100f)
    }

    private fun hint(name: String, enabled: Boolean, sound: String, priority: Int) =
        TpAuraSoundHint(this, name, enabled, sound, priority) { volume }
}
