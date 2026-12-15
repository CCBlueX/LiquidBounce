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
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.aiming.utils.RotationUtil.angleDifference
import net.ccbluex.liquidbounce.utils.client.player
import net.ccbluex.liquidbounce.utils.entity.rotation

internal class PacketRotationBurst(
    private val tracker: ServerRotationTracker,
    private val looks: Looks,
) {

    private class Entry(val target: RotationTarget, val watcher: RotationManager.Watcher?)

    private val pending = ArrayList<RotationTarget>()
    private val batch = ArrayList<Entry>()

    fun add(target: RotationTarget) {
        pending.add(target)
    }

    fun clear() {
        pending.clear()
        batch.clear()
    }

    fun flush(
        watchers: Reference2ObjectOpenHashMap<RotationTarget, RotationManager.Watcher>,
        isAllowed: (RotationTarget) -> Boolean,
        currentRotation: () -> Rotation?,
    ) {
        for (target in pending) {
            batch.add(Entry(target, watchers.remove(target)))
        }
        pending.clear()
        try {
            for (entry in batch) {
                send(entry, isAllowed, currentRotation)
            }
        } finally {
            batch.clear()
        }
    }

    private fun send(
        entry: Entry,
        isAllowed: (RotationTarget) -> Boolean,
        currentRotation: () -> Rotation?,
    ) {
        if (!isAllowed(entry.target)) {
            return
        }

        val goal = entry.target.rotation(currentRotation() ?: player.rotation).normalize()
        if (!looks.offer(goal, entry.target) && entry.watcher == null) {
            return
        }

        val before = tracker.serverRotation
        val isSent = tracker.sendRotationIfChanged(goal)
        try {
            looks.settle()
            entry.watcher?.onGoing(goal)
        } finally {
            if (isSent) {
                tracker.sendRotationIfChanged(Rotation(goal.yaw + angleDifference(before.yaw, goal.yaw), before.pitch))
            }
        }
    }

}
