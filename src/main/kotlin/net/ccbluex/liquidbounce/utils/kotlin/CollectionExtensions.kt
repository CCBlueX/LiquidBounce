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

@file:Suppress("NOTHING_TO_INLINE", "TooManyFunctions", "PLATFORM_CLASS_MAPPED_TO_KOTLIN")

package net.ccbluex.liquidbounce.utils.kotlin

import it.unimi.dsi.fastutil.objects.ObjectArraySet
import it.unimi.dsi.fastutil.objects.ObjectImmutableList
import it.unimi.dsi.fastutil.objects.ObjectLinkedOpenHashSet
import net.ccbluex.fastutil.swap
import net.minecraft.world.level.block.ColorCollection
import net.minecraft.world.level.block.WeatheringCopperCollection
import java.util.Collections
import java.util.SequencedCollection
import java.util.function.Predicate
import java.util.stream.Stream
import java.util.Collection as JavaCollection

inline fun <T> Stream<T>?.orEmpty(): Stream<T> = this ?: Stream.empty()

fun <T> Array<out T>?.unmodifiable(): List<T> =
    when {
        isNullOrEmpty() -> emptyList()
        size == 1 -> Collections.singletonList(this[0])
        else -> ObjectImmutableList(this)
    }

fun <E> Collection<E>.toOrderedSet(): Set<E> {
    return when (this.size) {
        0 -> emptySet()
        1 -> Collections.singleton(if (this is SequencedCollection) this.first else this.iterator().next())
        in 2..4 -> ObjectArraySet(this)
        else -> ObjectLinkedOpenHashSet(this)
    }
}

fun <T> Iterable<Predicate<T>>.matchesAny(t: T): Boolean =
    any { it.test(t) }

fun <T> Iterable<Predicate<T>>.matchesAll(t: T): Boolean =
    all { it.test(t) }

inline fun <reified T> MutableCollection<T>.drainToArray(): Array<T> {
    val r = this.toTypedArray()
    this.clear()
    return r
}

fun <T> MutableCollection<T>.drainToList(): List<T> {
    val r = this.toList()
    this.clear()
    return r
}

inline fun <T : Any> Array<T?>.getOrSet(index: Int, defaultValue: () -> T): T {
    val t = get(index)
    if (t != null) return t
    val y = defaultValue()
    set(index, y)
    return y
}

/**
 * Returns a new list ordered by a greedy nearest-neighbor chain.
 *
 * Starting from [start], repeatedly selects the remaining element whose
 * [position] is closest according to [distanceSqr] (null positions are
 * treated as infinitely far).
 *
 * Each [position] of elements will only be computed once.
 */
@Suppress("UNCHECKED_CAST")
inline fun <T, K> Collection<T>.nearestFirstChain(
    start: K,
    position: (T) -> K?,
    distanceSqr: (K, K) -> Double,
): List<T> {
    if (isEmpty()) return []
    val chain = (this as JavaCollection<*>).toArray()
    val pos = Array<Any?>(chain.size) { position(chain[it] as T) }

    var cursor = start
    for (i in chain.indices) {
        var best = i
        var bestDist = Double.MAX_VALUE
        for (j in i until chain.size) {
            val d = pos[j]?.let { distanceSqr(cursor, it as K) } ?: Double.MAX_VALUE
            if (d < bestDist) {
                bestDist = d
                best = j
            }
        }
        if (best != i) {
            chain.swap(i, best)
            pos.swap(i, best)
        }
        pos[i]?.let { cursor = it as K }
    }

    return ObjectImmutableList(chain) as List<T>
}

operator fun <T : Any> ColorCollection<T>.contains(e: T) =
    e === this.white ||
        e === this.orange ||
        e === this.magenta ||
        e === this.lightBlue ||
        e === this.yellow ||
        e === this.lime ||
        e === this.pink ||
        e === this.gray ||
        e === this.lightGray ||
        e === this.cyan ||
        e === this.purple ||
        e === this.blue ||
        e === this.brown ||
        e === this.green ||
        e === this.red ||
        e === this.black

fun <T : Any> MutableCollection<T>.addAll(other: ColorCollection<T>) =
    other.forEach(this::add)

operator fun <T : Any> WeatheringCopperCollection<T>.contains(e: T) =
    this.weathering.contains(e) || this.waxed.contains(e)

operator fun <T : Any> WeatheringCopperCollection.ByState<T>.contains(e: T) =
    e === this.unaffected || e === this.exposed || e === this.weathered || e === this.oxidized

fun <T : Any> MutableCollection<T>.addAll(other: WeatheringCopperCollection<T>) =
    other.forEach(this::add)
