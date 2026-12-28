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

package net.ccbluex.liquidbounce.config.types

import net.ccbluex.liquidbounce.config.gson.stategies.Exclude
import net.ccbluex.liquidbounce.utils.math.sq
import kotlin.properties.ReadOnlyProperty

/**
 * Ranged value adds support for closed ranges
 */
class RangedValue<T : Any>(
    name: String,
    aliases: List<String> = emptyList(),
    defaultValue: T,
    @Exclude val range: ClosedRange<*>,
    @Exclude val suffix: String,
    valueType: ValueType
) : Value<T>(name, aliases, defaultValue, valueType) {

    init {
        onChange { coerce(it) }
    }

    /**
     * Keeps scalar values and both ends of range values inside [range].
     */
    @Suppress("UNCHECKED_CAST")
    private fun coerce(value: T): T {
        val lower = range.start
        val upper = range.endInclusive

        return when (value) {
            is Int -> value.coerceIn(lower as Int, upper as Int) as T
            is Long -> value.coerceIn(lower as Long, upper as Long) as T
            is Float -> value.coerceIn(lower as Float, upper as Float) as T
            is Double -> value.coerceIn(lower as Double, upper as Double) as T
            is IntRange -> {
                val first = value.first.coerceIn(lower as Int, upper as Int)
                val last = value.last.coerceIn(lower as Int, upper as Int)
                (first..last) as T
            }
            is LongRange -> {
                val first = value.first.coerceIn(lower as Long, upper as Long)
                val last = value.last.coerceIn(lower as Long, upper as Long)
                (first..last) as T
            }
            is ClosedFloatingPointRange<*> -> when (value.start) {
                is Float -> {
                    val first = (value.start as Float).coerceIn(lower as Float, upper as Float)
                    val last = (value.endInclusive as Float).coerceIn(lower as Float, upper as Float)
                    (first..last) as T
                }
                is Double -> {
                    val first = (value.start as Double).coerceIn(lower as Double, upper as Double)
                    val last = (value.endInclusive as Double).coerceIn(lower as Double, upper as Double)
                    (first..last) as T
                }
                else -> value
            }
            else -> value
        }
    }

    @Suppress("UNCHECKED_CAST")
    override fun setByString(string: String) {
        if (this.inner is ClosedRange<*>) {
            val split = string.split("..")

            require(split.size == 2)

            val closedRange = this.inner as ClosedRange<*>

            val newValue = when (closedRange.start) {
                is Int -> split[0].toInt()..split[1].toInt()
                is Long -> split[0].toLong()..split[1].toLong()
                is Float -> split[0].toFloat()..split[1].toFloat()
                is Double -> split[0].toDouble()..split[1].toDouble()
                else -> error("unrecognised range value type")
            }

            set(newValue as T)
        } else {
            val translationFunction: (String) -> Any = when (this.inner) {
                is Int -> String::toInt
                is Long -> String::toLong
                is Float -> String::toFloat
                is Double -> String::toDouble
                else -> error("unrecognised value type")
            }

            set(translationFunction(string) as T)
        }
    }

    companion object {
        @JvmStatic
        fun RangedValue<ClosedFloatingPointRange<Float>>.squared():
            ReadOnlyProperty<Any?, ClosedFloatingPointRange<Float>> {
            val current = get()
            var value = current.start.sq()..current.endInclusive.sq()
            onChanged {
                value = it.start.sq()..it.endInclusive.sq()
            }
            return ReadOnlyProperty { _, _ -> value }
        }
    }

}
