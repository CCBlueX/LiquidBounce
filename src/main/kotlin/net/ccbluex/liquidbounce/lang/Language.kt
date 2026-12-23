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

/*
 * LiquidBounce Hacked Client
 * A free open source mixin-based injection hacked client for Minecraft using Minecraft Forge.
 * https://github.com/CCBlueX/LiquidBounce/
 */
package net.ccbluex.liquidbounce.lang

import com.google.gson.JsonObject
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import net.ccbluex.liquidbounce.api.core.ApiConfig
import net.ccbluex.liquidbounce.api.core.withScope
import net.ccbluex.liquidbounce.config.gson.util.readJson
import net.ccbluex.liquidbounce.config.types.group.ValueGroup
import net.ccbluex.liquidbounce.config.types.list.Tagged
import net.ccbluex.liquidbounce.event.EventListener
import net.ccbluex.liquidbounce.event.EventManager
import net.ccbluex.liquidbounce.event.events.ClientLanguageChangedEvent
import net.ccbluex.liquidbounce.event.events.ResourceReloadEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.addon.AddonApi
import net.ccbluex.liquidbounce.utils.client.NullableBypass.mc
import net.ccbluex.liquidbounce.utils.client.logger
import net.fabricmc.loader.api.FabricLoader
import net.minecraft.locale.Language
import net.minecraft.network.chat.FormattedText
import net.minecraft.network.chat.MutableComponent
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CopyOnWriteArraySet

@AddonApi
fun translation(key: String, vararg args: Any?): MutableComponent =
    MutableComponent.create(ClientTranslatableContents(key, args))

object TranslationManager : ValueGroup("Language") {

    data class LanguageChoice(override val tag: String, val code: String? = null) : Tagged {

        override val tagAliases get() = listOfNotNull(code.takeIf { it != tag })

        companion object {
            val AUTO = LanguageChoice("Auto")
        }

    }

    private val languageChoices = CopyOnWriteArraySet(
        listOf(
            LanguageChoice.AUTO,
            LanguageChoice("English (US)", "en_us"),
            LanguageChoice("English (Pirate)", "en_pt"),
            LanguageChoice("German", "de_de"),
            LanguageChoice("Japanese", "ja_jp"),
            LanguageChoice("Chinese (Simplified)", "zh_cn"),
            LanguageChoice("Chinese (Traditional)", "zh_tw"),
            LanguageChoice("Russian", "ru_ru"),
            LanguageChoice("Ukrainian", "uk_ua"),
            LanguageChoice("Portuguese (Brazil)", "pt_br"),
            LanguageChoice("Turkish", "tr_tr"),
            LanguageChoice("Dutch (Netherlands)", "nl_nl"),
            LanguageChoice("Dutch (Belgium)", "nl_be"),
        )
    )

    var clientLanguage: LanguageChoice by enumChoice("ClientLanguage", LanguageChoice.AUTO, languageChoices)
        .onChanged { _ -> select() }

    @Suppress("unused")
    private val reloadListener = object : EventListener {
        private val resourceReloadHandler = handler<ResourceReloadEvent> { select() }
    }

    override fun prepareDeserialize(jsonObject: JsonObject) {
        for (value in jsonObject.getAsJsonArray("value").map { it.asJsonObject }) {
            if (value["name"].asString == "ClientLanguage") {
                languageChoices.addLanguage(value["value"].asString)
            }
        }
    }

    private const val COMMON_UNDERSTOOD_LANGUAGE = "en_us"

    val languageCodes: Set<String>
        get() = languageChoices.mapNotNullTo(linkedSetOf(), LanguageChoice::code)

    private val languageRegistry = ConcurrentHashMap<String, MergedLanguage>()

    fun interface TranslationSource {
        fun load(code: String): Map<String, String>?
    }

    private val clientTranslations = TranslationSource { code ->
        javaClass.getResourceAsStream("/resources/liquidbounce/lang/$code.json")
            ?.readJson<HashMap<String, String>>()
    }

    private val downloadedTranslations = DownloadedTranslationSource()

    private val sources = CopyOnWriteArrayList(
        if (FabricLoader.getInstance().isDevelopmentEnvironment) {
            listOf(clientTranslations, downloadedTranslations)
        } else {
            listOf(downloadedTranslations, clientTranslations)
        }
    )

    private val downloading = Mutex()

    private var selectedCode: String? = null

    /**
     * Earlier sources win, so an add-on cannot override a built-in or downloaded key.
     */
    fun registerSource(source: TranslationSource) {
        sources += source
        languageRegistry.clear()
    }

    private fun loadLanguage(code: String) =
        languageRegistry.computeIfAbsent(code) { MergedLanguage.loadFrom(sources, it) }

    private fun select() {
        applyLanguage()
        if (ApiConfig.isSkipping) {
            return
        }

        withScope {
            downloading.withLock {
                val isIndexChanged = downloadedTranslations.refresh()
                if (downloadedTranslations.download(currentLanguageCode()) || isIndexChanged) {
                    applyLanguage(isUpdated = true)
                }
            }
        }
    }

    @Synchronized
    private fun applyLanguage(isUpdated: Boolean = false) {
        downloadedTranslations.codes.forEach(languageChoices::addLanguage)

        val code = currentLanguageCode()
        if (isUpdated) {
            languageRegistry[code] = MergedLanguage.loadFrom(sources, code)
            languageRegistry.keys.retainAll(setOf(COMMON_UNDERSTOOD_LANGUAGE, code))
        } else {
            loadLanguage(code)
        }

        if (isUpdated || code != selectedCode) {
            selectedCode = code
            EventManager.callEvent(ClientLanguageChangedEvent())
        }
    }

    fun languageChoiceFromCode(code: String): LanguageChoice? {
        if (code.isBlank()) {
            return null
        }

        return languageChoices.firstOrNull { language ->
            language.code.equals(code, true)
        }
    }

    private fun currentLanguageCode(): String {
        clientLanguage.code?.let { return it }

        val code = mc()?.options?.languageCode ?: return COMMON_UNDERSTOOD_LANGUAGE
        return code.takeIf { languageChoiceFromCode(it) != null || downloadedTranslations.has(it) }
            ?: COMMON_UNDERSTOOD_LANGUAGE
    }

    fun loadDefault() {
        loadLanguage(COMMON_UNDERSTOOD_LANGUAGE)
        applyLanguage()
    }

    fun getLanguage() = loadLanguage(currentLanguageCode())

    fun getCommonLanguage() = loadLanguage(COMMON_UNDERSTOOD_LANGUAGE)

    fun hasFallbackTranslation(key: String) = getCommonLanguage().has(key)

}

private fun MutableSet<TranslationManager.LanguageChoice>.addLanguage(name: String) {
    if (none { it.tag.equals(name, true) || it.code.equals(name, true) }) {
        add(TranslationManager.LanguageChoice(name, name))
    }
}

class MergedLanguage(private val translations: Map<String, String>) : Language() {

    private fun getTranslation(key: String) = translations[key]

    /**
     * Get a translation for the given key.
     * If the translation is not found, the fallback will be used.
     * If the fallback is not found, the key will be returned.
     *
     * Be careful when using this method that it will not cause a stack overflow.
     * Use [getTranslation] instead.
     */
    override fun getOrDefault(key: String, fallback: String) = getTranslation(key)
        ?: TranslationManager.getCommonLanguage().getTranslation(key)
        ?: fallback

    override fun has(key: String) = translations.containsKey(key)

    override fun isDefaultRightToLeft() = false

    override fun getVisualOrder(text: FormattedText) = Language.DEFAULT_INSTANCE.getVisualOrder(text)

    companion object {
        fun loadFrom(sources: List<TranslationManager.TranslationSource>, code: String): MergedLanguage {
            val merged = HashMap<String, String>()

            for (source in sources) {
                val translations = runCatching { source.load(code) }
                    .onFailure { logger.error("Translation source failed for $code", it) }
                    .getOrNull() ?: continue

                for ((key, value) in translations) {
                    merged.putIfAbsent(key, value)
                }
            }

            logger.info("Loaded language $code (${merged.size} keys)")
            return MergedLanguage(merged)
        }
    }

}
