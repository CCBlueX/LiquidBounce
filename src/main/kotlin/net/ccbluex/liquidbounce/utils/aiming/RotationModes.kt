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

import kotlinx.coroutines.Job
import net.ccbluex.liquidbounce.config.types.group.Mode
import net.ccbluex.liquidbounce.config.types.group.ModeValueGroup
import net.ccbluex.liquidbounce.event.EventListener
import net.ccbluex.liquidbounce.event.EventState
import net.ccbluex.liquidbounce.event.events.PlayerNetworkMovementTickEvent
import net.ccbluex.liquidbounce.event.launchSequence
import net.ccbluex.liquidbounce.event.waitMatches
import net.ccbluex.liquidbounce.event.waitTicks
import net.ccbluex.liquidbounce.features.module.MinecraftShortcuts
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.aiming.data.Surface
import net.ccbluex.liquidbounce.utils.entity.rotation
import net.ccbluex.liquidbounce.utils.kotlin.EventPriorityConvention.FIRST_PRIORITY
import net.ccbluex.liquidbounce.utils.kotlin.Priority
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket

sealed class RotationMode(
    name: String,
    private val modeValueGroup: ModeValueGroup<RotationMode>,
    val eventListener: EventListener,
) : Mode(name), MinecraftShortcuts {

    /**
     * Already sends the packet on post-move.
     * This might get us a little advantage because the packets are added a little bit earlier to the server tick queue.
     *
     * The downside is that it is not legit and will flag post-rotation checks on some anti-cheats.
     */
    val postMove by boolean("PostMove", false)

    /**
     * Instantly sends the action if possible.
     * This does not account for packet order and might flag on some anti-cheats.
     *
     * PostMove might be irrelevant if this is enabled.
     */
    val instant by boolean("Instant", false)

    abstract fun <T : Any> rotate(rotation: Rotation, surface: Surface?, hit: (Rotation) -> T?, onHit: (T) -> Unit)

    /**
     * With [postMove], waits for the movement packet, which is enough while nothing rotates. Otherwise waits for the
     * next tick.
     */
    protected fun afterMovementPacket(key: Any, action: () -> Unit) {
        if (instant) {
            return action()
        }

        schedule(key, action)
    }

    private val pending = LinkedHashMap<Class<*>, () -> Unit>()
    private var job: Job? = null

    protected fun schedule(key: Any, action: () -> Unit) {
        pending[key.javaClass] = action
        job = eventListener.launchSequence(job) {
            try {
                waitForAction()
                pending.values.toList().forEach { it() }
            } finally {
                pending.clear()
            }
        }
    }

    protected open suspend fun waitForAction() {
        if (postMove) {
            eventListener.waitMatches<PlayerNetworkMovementTickEvent>(FIRST_PRIORITY) {
                it.state == EventState.POST
            }
        }

        if (!postMove || RotationManager.currentRotation != null) {
            waitTicks(1)
        }
    }

    override val parent: ModeValueGroup<*>
        get() = modeValueGroup

}

class NormalRotationMode(
    modeValueGroup: ModeValueGroup<RotationMode>,
    eventListener: EventListener,
    val priority: Priority = Priority.IMPORTANT_FOR_USAGE_2,

    // some modules might want to aim even tho it was instantly executed because the player's rotation should not
    // snap back as the same rotation might be needed for the next action
    private val aimAfterInstantAction: Boolean = false
) : RotationMode("Normal", modeValueGroup, eventListener) {

    val rotations = tree(RotationsValueGroup(this))
    val ignoreOpenInventory by boolean("IgnoreOpenInventory", true)

    override fun <T : Any> rotate(rotation: Rotation, surface: Surface?, hit: (Rotation) -> T?, onHit: (T) -> Unit) {
        val target = rotations.toRotationTarget(rotation, considerInventory = !ignoreOpenInventory, surface = surface)

        // Sent at once, so the server judges it with the rotation it already has
        val found = if (instant) hit(RotationManager.serverRotation) else null
        if (found != null) {
            if (aimAfterInstantAction) {
                RotationManager.setRotationTarget(target, priority, eventListener)
            }
            return onHit(found)
        }

        RotationManager.setRotationTarget(target, priority, eventListener) { going ->
            val met = hit(going) ?: return@setRotationTarget
            if (!postMove) {
                return@setRotationTarget onHit(met)
            }

            schedule(onHit) { onHit(met) }
        }
    }

    override suspend fun waitForAction() {
        eventListener.waitMatches<PlayerNetworkMovementTickEvent>(FIRST_PRIORITY) {
            it.state == EventState.POST
        }
    }

}

class NoRotationMode(modeValueGroup: ModeValueGroup<RotationMode>, eventListener: EventListener)
    : RotationMode("None", modeValueGroup, eventListener) {

    val send by boolean("SendRotationPacket", false)

    override fun <T : Any> rotate(rotation: Rotation, surface: Surface?, hit: (Rotation) -> T?, onHit: (T) -> Unit) =
        afterMovementPacket(onHit) {
            if (send) {
                val fixedRotation = rotation.normalize()
                network.send(
                    ServerboundMovePlayerPacket.Rot(
                        fixedRotation.yaw, fixedRotation.pitch, player.onGround(),
                        player.horizontalCollision
                    )
                )
            }

            hit(rotation)?.let(onHit)
        }

}

/**
 * Never rotates. The action only goes out when [rotate]'s hit holds for the rotation the player already has, so the
 * player's own crosshair decides what gets hit.
 */
class CrosshairRotationMode(modeValueGroup: ModeValueGroup<RotationMode>, eventListener: EventListener)
    : RotationMode("Crosshair", modeValueGroup, eventListener) {

    override fun <T : Any> rotate(rotation: Rotation, surface: Surface?, hit: (Rotation) -> T?, onHit: (T) -> Unit) =
        afterMovementPacket(onHit) { hit(player.rotation)?.let(onHit) }

}
