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
import net.ccbluex.liquidbounce.config.types.list.Tagged
import net.ccbluex.liquidbounce.event.EventListener
import net.ccbluex.liquidbounce.event.events.GameTickEvent
import net.ccbluex.liquidbounce.event.events.KeybindIsPressedEvent
import net.ccbluex.liquidbounce.event.events.KeyboardKeyEvent
import net.ccbluex.liquidbounce.event.events.MouseButtonEvent
import net.ccbluex.liquidbounce.event.handler
import net.minecraft.client.KeyMapping

internal enum class TpAuraManualTrigger(override val tag: String) : Tagged {
    LEFT_CLICK("LeftClick"),
    RIGHT_CLICK("RightClick"),
    JUMP("Jump"),
    SNEAK("Sneak"),
}

internal class TpAuraAttackManually(
    parent: EventListener,
    private val tickCount: () -> Int,
    private val canTrigger: () -> Boolean,
) : ToggleableValueGroup(parent, "AttackManually", false) {
    val trigger by enumChoice("Trigger", TpAuraManualTrigger.LEFT_CLICK)
    val preventExtraAction by boolean("PreventExtraAction", true)
    val showRoute by boolean("ShowRoute", true)
    val refreshInterval by int("RefreshInterval", 8, 1..20, "ticks")

    var isTriggered = false
    var refreshAt = 0
    private var suppressBinding: KeyMapping? = null
    private var suppressUntil = -1

    fun resetTrigger() {
        isTriggered = false
        refreshAt = 0
    }

    fun extendSuppression(tick: Int) {
        suppressUntil = tick + 3
    }

    override fun onDisabled() {
        isTriggered = false
        suppressBinding = null
    }

    private fun binding(): KeyMapping = when (trigger) {
        TpAuraManualTrigger.LEFT_CLICK -> mc.options.keyAttack
        TpAuraManualTrigger.RIGHT_CLICK -> mc.options.keyUse
        TpAuraManualTrigger.JUMP -> mc.options.keyJump
        TpAuraManualTrigger.SNEAK -> mc.options.keyShift
    }

    private fun onTrigger() {
        if (isTriggered || !canTrigger()) return

        isTriggered = true
        refreshAt = 0
        if (preventExtraAction) {
            suppressBinding = binding()
            suppressUntil = tickCount() + 60
        }
    }

    @Suppress("unused")
    private val mouseHandler = handler<MouseButtonEvent> { event ->
        if (event.isPressed && mc.gui.screen() == null && event.key == binding().key) {
            onTrigger()
        }
    }

    @Suppress("unused")
    private val keyHandler = handler<KeyboardKeyEvent> { event ->
        if (event.isPressed && !event.isRepeat && mc.gui.screen() == null && event.key == binding().key) {
            onTrigger()
        }
    }

    @Suppress("unused")
    private val suppressHandler = handler<KeybindIsPressedEvent> { event ->
        val key = suppressBinding ?: return@handler
        if (tickCount() > suppressUntil) {
            suppressBinding = null
            return@handler
        }
        if (event.keyBinding === key) {
            event.isPressed = false
            key.clickCount = 0
        }
    }

    @Suppress("unused")
    private val suppressClickHandler = handler<GameTickEvent> {
        val key = suppressBinding ?: return@handler
        if (tickCount() > suppressUntil) {
            suppressBinding = null
            return@handler
        }
        key.clickCount = 0
    }
}
