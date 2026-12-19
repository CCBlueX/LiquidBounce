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
package net.ccbluex.liquidbounce.features.command.commands.client.client

import net.ccbluex.fastutil.mapToArray
import net.ccbluex.liquidbounce.config.ConfigSystem
import net.ccbluex.liquidbounce.features.command.arguments.ClientStringArgumentType
import net.ccbluex.liquidbounce.features.command.brigadier.CmdLiteralScope
import net.ccbluex.liquidbounce.features.command.brigadier.get
import net.ccbluex.liquidbounce.features.command.brigadier.suggestions
import net.ccbluex.liquidbounce.features.global.GlobalManager
import net.ccbluex.liquidbounce.lang.TranslationManager
import net.ccbluex.liquidbounce.utils.client.chat
import net.ccbluex.liquidbounce.utils.client.regular

object CommandClientLanguageSubcommand {
    fun CmdLiteralScope.language() {
        literal("language") {
            literal("list") {
                exec {
                    chat(regular("Available languages:"))
                    chat(texts = TranslationManager.languageCodes.mapToArray { regular("-> $it") })
                    1
                }
            }
            literal("set") {
                argument(
                    "language",
                    ClientStringArgumentType.word(),
                    suggestions(strings = { TranslationManager.languageCodes }),
                ) { language ->
                    exec { ctx ->
                        val code = ctx.get(language)
                        val choice = TranslationManager.languageChoiceFromCode(code)
                        if (choice == null) {
                            val message = when (code) {
                                in TranslationManager.languageCodes -> "$code is used when Minecraft is set to it."
                                else -> "Language not found."
                            }
                            chat(regular(message))
                            return@exec 1
                        }

                        chat(regular("Setting language to ${choice.tag}..."))
                        TranslationManager.clientLanguage = choice

                        ConfigSystem.store(GlobalManager)
                        1
                    }
                }
            }
            literal("unset") {
                exec {
                    chat(regular("Unset override language..."))
                    TranslationManager.clientLanguage = TranslationManager.LanguageChoice.AUTO
                    ConfigSystem.store(GlobalManager)
                    1
                }
            }
        }
    }
}
