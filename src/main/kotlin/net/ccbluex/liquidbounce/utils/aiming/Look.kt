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

import it.unimi.dsi.fastutil.objects.ReferenceArrayList
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.suspendCancellableCoroutine
import net.ccbluex.liquidbounce.event.EventListener
import net.ccbluex.liquidbounce.event.Guards
import net.ccbluex.liquidbounce.event.activeGuards
import net.ccbluex.liquidbounce.event.requires
import net.ccbluex.liquidbounce.features.addon.AddonApi
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.client.mc
import net.ccbluex.liquidbounce.utils.kotlin.Priority
import kotlin.coroutines.CoroutineContext

@AddonApi
suspend fun <T : Any> EventListener.lookAt(
    priority: Priority,
    target: () -> RotationTarget,
    hit: RotationTarget.(going: Rotation) -> T?,
): T {
    val context = currentCoroutineContext()
    val guards = context.activeGuards()
    val result = suspendCancellableCoroutine { continuation ->
        val look = Look(continuation, guards, this, priority.priority, target, hit)
        val looks = context[Looks]
        when {
            looks != null -> looks.add(look)
            mc.isSameThread -> RotationManager.looks.add(look)
            else -> mc.execute { RotationManager.looks.add(look) }
        }
    }
    guards?.broken()?.let { throw it }
    return result
}

@AddonApi
suspend fun EventListener.lookAt(priority: Priority, target: () -> RotationTarget): Rotation =
    lookAt(priority, target) { going -> going.takeIf { isMetBy(it) } }

class Looks : CoroutineContext.Element {

    override val key: CoroutineContext.Key<*>
        get() = Key

    companion object Key : CoroutineContext.Key<Looks>

    fun interface Submitter {
        fun submit(target: RotationTarget, priority: Int, provider: EventListener)
    }

    private val waiting = ReferenceArrayList<Look<*>>()

    val size: Int
        get() = waiting.size

    internal fun add(look: Look<*>) {
        waiting.add(look)
    }

    fun request(submit: Submitter) {
        for (i in 0 until waiting.size) {
            waiting[i].request(submit)
        }
    }

    fun offer(going: Rotation, requests: List<RotationTarget>) {
        for (i in 0 until waiting.size) {
            waiting[i].offer(going, requests)
        }
    }

    fun offer(going: Rotation, request: RotationTarget): Boolean {
        var isMet = false
        for (i in 0 until waiting.size) {
            isMet = waiting[i].offer(going, request) || isMet
        }
        return isMet
    }

    fun settle() {
        var ready: MutableList<Look<*>>? = null
        waiting.removeIf { look ->
            look.isDone.also { done ->
                if (done) {
                    (ready ?: ArrayList<Look<*>>(1).also { ready = it }).add(look)
                }
            }
        }
        ready?.forEach { it.resume() }
    }

}

internal class Look<T : Any>(
    private val continuation: CancellableContinuation<T>,
    private val guards: Guards?,
    private val provider: EventListener,
    private val priority: Int,
    private val target: () -> RotationTarget,
    private val hit: RotationTarget.(Rotation) -> T?,
) {

    private var request: RotationTarget? = null
    private var outcome: Result<T>? = null

    fun request(submit: Looks.Submitter) {
        if (outcome != null || !continuation.isActive) {
            return
        }

        outcome = runCatching {
            guards?.broken()?.let { throw it }
            val planned = target()
            request = planned
            submit.submit(planned, priority, provider)
            return
        }
    }

    fun offer(going: Rotation, requests: List<RotationTarget>) {
        val request = request ?: return
        if (requests.any { it === request }) {
            offer(going, request)
        }
    }

    fun offer(going: Rotation, request: RotationTarget): Boolean {
        if (outcome != null || this.request !== request) {
            return false
        }

        outcome = runCatching { request.hit(going) ?: return false }
        return true
    }

    val isDone: Boolean
        get() = !continuation.isActive || outcome != null

    fun resume() {
        if (!continuation.isActive) {
            return
        }

        val outcome = outcome ?: return
        continuation.resumeWith(outcome)
    }

}
