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
@file:Suppress("NOTHING_TO_INLINE")

package net.ccbluex.liquidbounce.utils.client.error

import net.ccbluex.liquidbounce.LiquidBounce
import net.ccbluex.liquidbounce.utils.client.browseUrl
import net.ccbluex.liquidbounce.utils.client.error.errors.ClientError
import net.ccbluex.liquidbounce.utils.client.logger
import net.ccbluex.liquidbounce.utils.client.mc
import net.minecraft.util.Util
import net.minecraft.util.Util.OS.WINDOWS
import org.lwjgl.sdl.SDLMessageBox.SDL_MESSAGEBOX_BUTTON_ESCAPEKEY_DEFAULT
import org.lwjgl.sdl.SDLMessageBox.SDL_MESSAGEBOX_BUTTON_RETURNKEY_DEFAULT
import org.lwjgl.sdl.SDLMessageBox.SDL_MESSAGEBOX_ERROR
import org.lwjgl.sdl.SDLMessageBox.SDL_ShowMessageBox
import org.lwjgl.sdl.SDLMessageBox.SDL_ShowSimpleMessageBox
import org.lwjgl.sdl.SDL_MessageBoxButtonData
import org.lwjgl.sdl.SDL_MessageBoxData
import org.lwjgl.system.MemoryStack
import org.lwjgl.system.MemoryUtil
import kotlin.io.path.absolutePathString
import kotlin.io.path.div
import kotlin.math.min
import kotlin.system.exitProcess

internal const val ISSUE_URL = "https://github.com/CCBlueX/LiquidBounce/issues/new?template=bug_report.yml"

private val MAX_STACKTRACE_LINES = when (Util.getPlatform()) {
    WINDOWS -> 3
    else -> 1
}

/**
 * The ErrorHandler class is responsible for handling and reporting errors encountered by the application.
 */
class ErrorHandler private constructor(
    private val error: Throwable,
    private val quickFix: QuickFix? = null,
    private val additionalMessage: String? = null,
    private val needToReport: Boolean = true
) {
    companion {
        @JvmOverloads
        fun fatal(
            error: Throwable,
            quickFix: QuickFix? = null,
            needToReport: Boolean = true,
            additionalMessage: String? = null,
        ): Nothing {
            val finalQuickFix = quickFix ?: QuickFixes.entries.firstOrNull { it.testError(error) }
            val finalNeedToReport = if (error is ClientError) {
                error.needToReport
            } else {
                needToReport
            }

            ErrorHandler(error, finalQuickFix, additionalMessage, finalNeedToReport).apply {
                logger.error("An error occurred!", error)

                if (System.getenv("CI").isNullOrEmpty()) {
                    val report = ErrorReport(error, additionalMessage)
                    ErrorScreen.takeOver(report, quickFixText(), finalNeedToReport, ::exitWithMessage)
                }
                exitWithMessage()
            }
        }
    }

    private fun exitWithMessage(): Nothing {
        // The game is not ours to end: a load that throws is refused, and anything else fails alone
        if (LiquidBounce.hasStartedLate) {
            throw error
        }

        if (buildAndShowMessage()) {
            browseUrl(ISSUE_URL)
        }
        exitProcess(1)
    }

    private fun quickFixText(): String? {
        quickFix ?: return null
        quickFix()
        return builder.toString().trimEnd().also { builder.setLength(0) }
    }

    private inline val title get() = "${LiquidBounce.CLIENT_NAME} Nextgen"

    private val builder = StringBuilder()

    private inline fun header(): StringBuilder = builder.append(
        "$title has encountered an error!"
    )

    private inline fun quickFix(): StringBuilder = builder.apply {
        requireNotNull(quickFix)

        append(quickFix.description)
        appendLine(2)

        val messages = quickFix.messages
            .map {
                it.key to (it.value!!.showStepIndex to it.value!!.steps(error))
            }.filter {
                it.second.second?.isEmpty() == false
            }

        for ((index, instructions) in messages.withIndex()) {
            val (title, instruction) = instructions
            val (showStepIndex, step) = instruction

            requireNotNull(step)

            append("${title}:")
            appendLine()
            appendQuickFixInstructionStep(showStepIndex, step)

            if (index < quickFix.messages.size - 1) {
                appendLine(2)
            }
        }
    }

    private inline fun reportMessage(): StringBuilder = builder.apply {
        append(
            """
                Try restarting the client.
                Please report this issue to the developers on GitHub if the error keeps occurring.

                Include the following information:
            """.trimIndent())
        appendLine(2)

        systemSpecs()
        appendLine()

        error()
        appendLine(2)

        append("Also include you game log, which can be found at:")
        appendLine()
        append((mc.gameDirectory.toPath() / "logs" / "latest.log").absolutePathString())

        appendLine(2)
        append("Open new GitHub issue?")
    }

    private inline fun systemSpecs(): StringBuilder = builder.append(
        """
            OS: ${System.getProperty("os.name")} (${System.getProperty("os.arch")})
            Java: ${System.getProperty("java.version")}
            Client version: ${LiquidBounce.clientVersion} (${LiquidBounce.clientCommit})
        """.trimIndent()
    )

    private inline fun error(): StringBuilder = builder.apply {
        append("Error: ${error.message} (${error.javaClass.name})")
        appendLine()
        stacktrace()

        if (additionalMessage != null) {
            appendLine()
            append("Additional message: $additionalMessage")
        }
    }

    @Suppress("UnusedPrivateProperty")
    private inline fun stacktrace(): StringBuilder = builder.apply {
        val elements = error.stackTrace.asList()

        val displayed = min(elements.size, MAX_STACKTRACE_LINES)
        val displayedItems = elements.take(displayed)

        displayedItems.forEachIndexed { idx, item ->
            append("  at $item")

            if (idx < displayedItems.size - 1) {
                appendLine()
            }
        }

        (elements.size - displayedItems.size)
            .takeIf { it > 0 }
            ?.let {
                appendLine()
                append("  ... and $it more")
            }
    }

    @Suppress("MagicNumber")
    fun buildAndShowMessage(): Boolean {
        builder.apply {
            header()
            appendLine(2)

            if (quickFix != null) {
                quickFix()
                appendLine(3)
            }

            if (needToReport) {
                reportMessage()
            } else {
                systemSpecs()
                appendLine()
                error()
            }
        }

        val message = builder.toString().replace("\"", "").replace("'", "")

        return when {
            !System.getenv("CI").isNullOrEmpty() -> {
                logger.error(message)
                false
            }

            needToReport -> MemoryStack.stackPush().use { stack ->
                val buttons = SDL_MessageBoxButtonData.calloc(2, stack).also { buf ->
                    buf[0].set(
                        SDL_MESSAGEBOX_BUTTON_RETURNKEY_DEFAULT,
                        1,
                        stack.UTF8("Yes"),
                    )
                    buf[1].set(
                        SDL_MESSAGEBOX_BUTTON_ESCAPEKEY_DEFAULT,
                        0,
                        stack.UTF8("No"),
                    )
                }

                val messageBoxData = SDL_MessageBoxData.calloc(stack).set(
                    SDL_MESSAGEBOX_ERROR,
                    MemoryUtil.NULL,
                    stack.UTF8(title),
                    stack.UTF8(message),
                    buttons,
                    null,
                )

                val buttonIdBuf = stack.mallocInt(1)
                SDL_ShowMessageBox(messageBoxData, buttonIdBuf) && buttonIdBuf.get(0) == 1
            }

            else -> {
                SDL_ShowSimpleMessageBox(
                    SDL_MESSAGEBOX_ERROR,
                    title,
                    message,
                    MemoryUtil.NULL,
                )

                false
            }
        }
    }
}

private inline fun Appendable.appendQuickFixInstructionStep(
    showStepIndex: Boolean,
    steps: Array<String>
): Appendable = apply {
    steps
        .map {
            if (!it.endsWith('.')) {
                "$it."
            } else {
                it
            }
        }
        .withIndex()
        .joinToString("\n") { (index, line) ->
            val stepIndex = if (showStepIndex) {
                "${index + 1}."
            } else {
                "-"
            }

            "$stepIndex $line"
        }
        .let {
            if (it.isNotEmpty()) {
                append(it)
            }
        }
}

private inline fun Appendable.appendLine(times: Int = 1): Appendable = apply {
    repeat(times) {
        append('\n')
    }
}
