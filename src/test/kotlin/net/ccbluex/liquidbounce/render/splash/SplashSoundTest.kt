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
package net.ccbluex.liquidbounce.render.splash

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.lang.reflect.Proxy
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.Clip
import javax.sound.sampled.LineEvent
import javax.sound.sampled.LineListener
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class SplashSoundTest {
    private val sound = SplashSound(AudioFormat(44100f, 16, 1, true, false), ByteArray(32))

    @Test
    fun `muted playback never acquires a line`() = runBlocking {
        sound.play(0f) { error("Unexpected audio device access") }
    }

    @Test
    fun `the last cue stays open until playback stops`() = runBlocking {
        val line = TestLine()
        val cue = launch(start = CoroutineStart.UNDISPATCHED) { sound.play(1f) { line.clip } }
        assertTrue(line.started)
        assertEquals(0, line.closes)
        line.stop()
        withTimeout(5000) { cue.join() }
        assertEquals(1, line.closes)
    }

    @Test
    fun `a delayed stop after cancellation leaves the next playback alone`() = runBlocking {
        val old = TestLine()
        val next = TestLine()
        launch(start = CoroutineStart.UNDISPATCHED) { sound.play(1f) { old.clip } }.cancelAndJoin()
        assertEquals(1, old.closes)
        val replay = launch(start = CoroutineStart.UNDISPATCHED) { sound.play(1f) { next.clip } }
        old.stop()
        assertTrue(replay.isActive)
        assertEquals(0, next.closes)
        next.stop()
        withTimeout(5000) { replay.join() }
        assertEquals(1, next.closes)
    }

    @Test
    fun `failed open and start both release the line`() = runBlocking {
        for (failure in listOf("open", "start")) {
            val line = TestLine(failure)
            assertFailsWith<IllegalStateException> { sound.play(1f) { line.clip } }
            assertEquals(1, line.closes)
        }
    }

    private class TestLine(failure: String? = null) {
        private lateinit var listener: LineListener
        var started = false
        var closes = 0

        val clip = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(Clip::class.java)) { _, method, args ->
            when (method.name) {
                failure -> throw IllegalStateException()
                "open" -> Unit
                "isControlSupported" -> return@newProxyInstance false
                "addLineListener" -> listener = args[0] as LineListener
                "start" -> started = true
                "close" -> closes++
                else -> error("Unexpected clip call: $method")
            }
            null
        } as Clip

        fun stop() = listener.update(LineEvent(clip, LineEvent.Type.STOP, 16L))
    }
}
