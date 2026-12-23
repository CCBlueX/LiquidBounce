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
package net.ccbluex.liquidbounce.gametest

import net.ccbluex.gametest.harness.ClientGameTest
import net.ccbluex.liquidbounce.config.ConfigSystem
import net.ccbluex.liquidbounce.event.EventListener
import net.ccbluex.liquidbounce.event.events.ClientLanguageChangedEvent
import net.ccbluex.liquidbounce.lang.TranslationManager
import net.ccbluex.liquidbounce.lang.translation
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext

class LanguageGameTest : ClientGameTest(::test)

private fun test(context: ClientGameTestContext) {
    context.onClient {
        val saved = ConfigSystem.serializeValueGroup(TranslationManager)
        try {
            var isApplied = false
            val listener = object : EventListener {}
            listener.on(ClientLanguageChangedEvent::class.java) { isApplied = true }.use {
                TranslationManager.clientLanguage = checkNotNull(TranslationManager.languageChoiceFromCode("de_de"))
            }
            check(isApplied) { "The language was not applied at once" }
            check(translation("liquidbounce.generic.enabled").string == "Aktiviert") {
                "The German translation is not shown"
            }
        } finally {
            ConfigSystem.deserializeValueGroup(TranslationManager, saved)
        }
    }
}
