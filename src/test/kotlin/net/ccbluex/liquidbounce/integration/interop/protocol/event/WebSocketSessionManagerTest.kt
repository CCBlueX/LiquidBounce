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
package net.ccbluex.liquidbounce.integration.interop.protocol.event

import io.ktor.websocket.Frame
import io.ktor.websocket.WebSocketExtension
import io.ktor.websocket.WebSocketSession
import io.ktor.websocket.readText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals

class WebSocketSessionManagerTest {

    @Test
    fun `broadcast keeps the order of its messages`() = runBlocking {
        val session = RecordingSession()
        WebSocketSessionManager.add(session)

        try {
            val messages = List(2000) { it.toString() }
            for (message in messages) {
                WebSocketSessionManager.broadcast(message) { _, error -> throw error }
            }

            val received = List(messages.size) { (session.outgoing.receive() as Frame.Text).readText() }
            assertEquals(messages, received)
        } finally {
            WebSocketSessionManager.remove(session)
            session.cancel()
        }
    }

    private class RecordingSession : WebSocketSession {
        override val coroutineContext = Dispatchers.Default + Job()
        override var masking = false
        override var maxFrameSize = Long.MAX_VALUE
        override val incoming = Channel<Frame>()
        override val outgoing = Channel<Frame>(8)
        override val extensions = emptyList<WebSocketExtension<*>>()

        override suspend fun flush() = Unit

        @Deprecated("Use cancel() instead.", ReplaceWith("cancel()", "kotlinx.coroutines.cancel"))
        override fun terminate() = Unit
    }

}
