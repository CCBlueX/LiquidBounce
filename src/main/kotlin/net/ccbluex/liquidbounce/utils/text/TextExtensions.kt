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
@file:Suppress("NOTHING_TO_INLINE", "TooManyFunctions")

package net.ccbluex.liquidbounce.utils.text

import com.google.common.base.CaseFormat
import com.google.common.net.HostAndPort
import com.google.common.net.InetAddresses
import net.ccbluex.liquidbounce.annotations.ValueClassCandidate
import net.ccbluex.liquidbounce.render.engine.type.Color4b
import net.ccbluex.liquidbounce.utils.collection.Pools
import net.ccbluex.liquidbounce.utils.kotlin.unmodifiable
import net.minecraft.ChatFormatting
import net.minecraft.network.chat.ClickEvent
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.ComponentContents
import net.minecraft.network.chat.ComponentSerialization
import net.minecraft.network.chat.ComponentUtils
import net.minecraft.network.chat.FontDescription
import net.minecraft.network.chat.FormattedText
import net.minecraft.network.chat.HoverEvent
import net.minecraft.network.chat.MutableComponent
import net.minecraft.network.chat.Style
import net.minecraft.network.chat.TextColor
import net.minecraft.network.chat.contents.ObjectContents
import net.minecraft.network.chat.contents.PlainTextContents
import net.minecraft.network.chat.contents.TranslatableContents
import net.minecraft.network.chat.contents.objects.PlayerSprite
import net.minecraft.util.FormattedCharSequence
import net.minecraft.util.StringDecomposer
import net.minecraft.world.item.component.ResolvableProfile
import java.util.Optional
import java.util.function.Function
import java.util.function.UnaryOperator
import kotlin.contracts.ExperimentalContracts
import kotlin.contracts.InvocationKind
import kotlin.contracts.contract

inline fun String.stripMinecraftColorCodes(): String =
    ChatFormatting.stripFormatting(this)!!

internal fun String.decodeHtmlEntities(): String = replace("&amp;", "&")
    .replace("&#x2f;", "/", ignoreCase = true)
    .replace("&#x3a;", ":", ignoreCase = true)
    .replace("&#x3d;", "=", ignoreCase = true)
    .replace("&#x26;", "&", ignoreCase = true)
    .replace("&quot;", "\"")
    .replace("&#39;", "'")

inline fun String.asTextContent(): ComponentContents = PlainTextContents.create(this)

/**
 * A [Component] that renders this profile's head through the font, so it lines up with the surrounding text.
 */
fun ResolvableProfile.asPlayerHead(
    hat: Boolean = false,
    fallback: Component? = null,
): MutableComponent = MutableComponent.create(
    ObjectContents(PlayerSprite(this, hat), Optional.ofNullable(fallback))
)

/**
 * Returns a [MutableComponent] from the receiver.
 * If you just need a [Component], use [asPlainText] instead.
 */
inline fun String.asText(): MutableComponent = Component.literal(this)

/**
 * Returns an immutable [Component] from the receiver with [style].
 */
inline fun String.asPlainText(style: Style = Style.EMPTY): Component = PlainText.of(this, style)

/**
 * Returns an immutable [Component] from the receiver with [style].
 */
inline fun String.withFormat(style: Style = Style.EMPTY): FormattedCharSequence = PlainText.of(this, style)

/**
 * Returns an immutable [Component] from the receiver with [formatting].
 */
inline fun String.asPlainText(formatting: ChatFormatting): Component = PlainText.of(this, formatting)

/**
 * Returns an immutable [Component] from the receiver with [formatting].
 */
inline fun String.withFormat(formatting: ChatFormatting): FormattedCharSequence = PlainText.of(this, formatting)

inline operator fun Style.plus(formatting: ChatFormatting): Style = applyFormat(formatting)

inline operator fun Style.plus(color: TextColor): Style = withColor(color)

inline operator fun Style.plus(color: Color4b): Style = withColor(color.toTextColor())

inline operator fun Style.plus(clickEvent: ClickEvent): Style = withClickEvent(clickEvent)

inline operator fun Style.plus(hoverEvent: HoverEvent): Style = withHoverEvent(hoverEvent)

inline fun List<Component>.asText(): Component = TextList.of(this)

inline fun Array<out Component>.asText(): Component = TextList.of(this.unmodifiable())

inline fun textOf(vararg parts: Component): Component = parts.asText()

inline operator fun FormattedCharSequence.plus(other: FormattedCharSequence) =
    FormattedCharSequence.fromPair(this, other)

inline fun Array<out FormattedCharSequence>.composite() = FormattedCharSequence.composite(this.asList())

inline fun List<FormattedCharSequence>.composite() = FormattedCharSequence.composite(this)

@OptIn(ExperimentalContracts::class)
inline fun buildText(builderAction: TextBuilder.() -> Unit): Component {
    contract { callsInPlace(builderAction, InvocationKind.EXACTLY_ONCE) }

    val builder = TextBuilder()
    builder.builderAction()
    return builder.build()
}

/**
 * Joins a list of [String] into a single [Component] with the given [separator].
 */
@JvmName("stringsJoinToText")
fun Collection<String>.joinToText(separator: Component): Component =
    ComponentUtils.formatList(this, separator, PlainText::of)

/**
 * Joins a list of [String] into a single [Component] with the given [separator].
 */
@JvmName("objectsJoinToText")
inline fun <T : Any> Collection<T>.joinToText(separator: Component, formatter: Function<T, Component>): Component =
    ComponentUtils.formatList(this, separator, formatter)

/**
 * Joins a list of [Component] into a single [Component] with the given [separator].
 */
inline fun Collection<Component>.joinToText(separator: Component): Component =
    ComponentUtils.formatList(this, separator)

inline fun FormattedCharSequence.codePointsToString(): String =
    AppenderCharSink.codePointsToString(this)

fun FormattedCharSequence.toText(): Component {
    if (this is Component) return this

    val parts = TextBuilder()

    var currentStyle = Style.EMPTY
    val currentText = Pools.StringBuilder.borrow()

    this.accept { _, style, codePoint ->
        if (style != currentStyle) {
            if (currentText.isNotEmpty()) {
                parts += currentText.toString().asPlainText(currentStyle)
            }

            currentStyle = style

            currentText.setLength(0)
        }

        currentText.appendCodePoint(codePoint)

        return@accept true
    }

    if (currentText.isNotEmpty()) {
        parts += currentText.toString().asPlainText(currentStyle)
    }

    Pools.StringBuilder.recycle(currentText)

    return parts.build()
}

/**
 * Returns a new component with [contentMapper] applied to the contents and [styleMapper] applied to the style of every
 * part, or the receiver itself if nothing changed.
 */
fun Component.mapComponent(
    contentMapper: UnaryOperator<ComponentContents> = UnaryOperator.identity(),
    styleMapper: UnaryOperator<Style> = UnaryOperator.identity(),
): Component {
    val newContent = contentMapper.apply(contents)
    val newStyle = styleMapper.apply(style)
    val newSiblings = siblings.map { it.mapComponent(contentMapper, styleMapper) }

    return if (newContent === contents && newStyle == style && newSiblings == siblings) {
        this
    } else {
        MutableComponent.create(newContent).setStyle(newStyle).apply {
            siblings.addAll(newSiblings)
        }
    }
}

fun Component.sanitizeForSerialization(): Component =
    mapComponent(
        contentMapper = ComponentContents::translated,
        styleMapper = Style::stripNonSerializableFont,
    )

/**
 * Replaces font descriptions that [ComponentSerialization] cannot encode with the default font.
 *
 * @see FontDescription.CODEC
 */
private fun Style.stripNonSerializableFont(): Style =
    if (this.font is FontDescription.Resource) this else this.withFont(null)

fun ComponentContents.translated(): ComponentContents =
    (this as? TranslatableContents)?.toTranslatedString()?.asTextContent() ?: this

fun TranslatableContents.toTranslatedString(): String = buildString {
    visitUnbounded {
        append(it)

        Optional.empty<Nothing>()
    }
}

fun FormattedText.asFormattedCharSequence(): FormattedCharSequence =
    (this as? Component)?.visualOrderText ?: FormattedCharSequence { output ->
        StringDecomposer.iterateFormatted(this, Style.EMPTY, output)
    }

@Suppress("ComplexCondition")
private fun isColorCodeChar(char: Char): Boolean =
    char in '0'..'9'
        || char in 'a'..'f' || char in 'A'..'F'
        || char in 'k'..'o' || char in 'K'..'O'
        || char == 'r' || char == 'R'

/**
 * Translate alt color codes to minecraft color codes
 */
fun String.translateColorCodes(): String {
    val chars = toCharArray()
    for (i in 0 until chars.lastIndex) {
        if (chars[i] == '&' && isColorCodeChar(chars[i + 1])) {
            chars[i] = '§'
            chars[i + 1] = chars[i + 1].lowercaseChar()
        }
    }

    return String(chars)
}

fun String.capitalize(): String = replaceFirstChar {
    if (it.isLowerCase()) it.titlecase() else it.toString()
}

fun String.toLowerCamelCase(): String = CaseFormat.UPPER_CAMEL.to(CaseFormat.LOWER_CAMEL, this)

/** Removes a server port and IPv6 brackets without resolving the host. Invalid addresses are left intact. */
fun String.dropPort(): String {
    return try {
        // Bracketless IPv6 is accepted as a host without a port.
        HostAndPort.fromString(this).host
    } catch (_: IllegalArgumentException) {
        this
    }
}

private val IP_REGEX = Regex("^(?:[0-9]{1,3}\\.){3}[0-9]{1,3}$")

/**
 * Returns the root domain of the domain.
 *
 * This means it removes the subdomain from the domain.
 * If the domain is already a root domain or an IP address, do nothing.
 *
 * e.g.
 *   "sub.example.com" -> "example.com"
 *   "example.com." -> "example.com"
 *   "127.0.0.1" -> "127.0.0.1"
 */
fun String.rootDomain(): String {
    var domain = this.trim().lowercase()

    val ipv6 = ':' in domain && InetAddresses.isInetAddress(domain.removeSurrounding("[", "]").substringBefore('%'))
    if (ipv6 || domain.matches(IP_REGEX)) {
        // IP address
        return domain
    }

    // Check if domain ends with dot, if so, remove it
    if (domain.endsWith('.')) {
        domain = domain.dropLast(1)
    }

    val parts = domain.split('.')
    if (parts.size <= 2) {
        // Already a root domain
        return domain
    }

    return "${parts[parts.lastIndex - 1]}.${parts.last()}"
}

/**
 * Converts milliseconds to seconds, minutes, hours and days when present.
 */
fun Int.formatAsTime(): String {
    val seconds = this / 1000
    val minutes = seconds / 60
    val hours = minutes / 60
    val days = hours / 24

    return when {
        days > 0 -> "${days}d ${hours % 24}h ${minutes % 60}m ${seconds % 60}s"
        hours > 0 -> "${hours}h ${minutes % 60}m ${seconds % 60}s"
        minutes > 0 -> "${minutes}m ${seconds % 60}s"
        else -> "${seconds}s"
    }
}

fun Long.formatAsCapacity(): String {
    val units = arrayOf("B", "KB", "MB", "GB", "TB")
    var size = this.toDouble()
    var unitIndex = 0
    while (size >= 1024 && unitIndex < units.lastIndex) {
        size /= 1024
        unitIndex++
    }
    return if (unitIndex == 0) {
        "$this ${units[unitIndex]}"
    } else {
        "%.2f ${units[unitIndex]}".format(size)
    }
}

/**
 * Whether this is a LiquidProxy route, whose hostname works as its owner's subscription
 * and must never be shared.
 */
fun String.isSensitiveAddress(): Boolean {
    val host = substringBeforeLast(':').lowercase().trimEnd('.')
    return host.endsWith(".liquidbounce.net") || host.endsWith(".liquidproxy.net")
}

fun String.hideSensitiveAddress(): String {
    val idx = lastIndexOf(':')
    val host = if (idx == -1) this else substring(0, idx)
    // DNS ignores case and a trailing dot, so neither may keep a route visible
    val name = host.lowercase().trimEnd('.')

    // Hide possibly sensitive information from LiquidProxy
    val newHost = when {
        name.endsWith(".liquidbounce.net") -> "<redacted>.liquidbounce.net"
        name.endsWith(".liquidproxy.net") -> "<redacted>.liquidproxy.net"
        else -> host
    }

    return if (idx == -1) newHost else newHost + substring(idx)
}

@ValueClassCandidate
@JvmRecord
data class ColoredChar(val char: Char, val color: TextColor)

inline fun Char.colored(color: TextColor) = ColoredChar(this, color)

fun Char.repeat(n: Int): String = CharArray(n) { this }.concatToString()

/**
 * Generates a progress bar based on the [percent]age (range 0 to 100).
 */
fun textLoadingBar(
    percent: Int,
    progress: ColoredChar = '█'.colored(TextColor.WHITE),
    remaining: ColoredChar = '░'.colored(TextColor.DARK_GRAY),
    length: Int = 10
): Component {
    val clampedPercent = percent.coerceIn(0, 100)
    val filledBars = clampedPercent * length / 100

    val progressPart = progress.char.repeat(filledBars)
    val remainingPart = remaining.char.repeat(length - filledBars)

    return textOf(
        progressPart.asPlainText(Style.EMPTY + progress.color),
        remainingPart.asPlainText(Style.EMPTY + remaining.color),
    )
}
