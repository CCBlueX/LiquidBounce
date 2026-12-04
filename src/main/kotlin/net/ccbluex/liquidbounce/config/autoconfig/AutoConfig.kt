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
package net.ccbluex.liquidbounce.config.autoconfig

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import net.ccbluex.liquidbounce.LiquidBounce
import net.ccbluex.liquidbounce.LiquidBounce.CLIENT_NAME
import net.ccbluex.liquidbounce.api.types.enums.AutoSettingsStatusType
import net.ccbluex.liquidbounce.api.types.enums.AutoSettingsType
import net.ccbluex.liquidbounce.config.ConfigSystem
import net.ccbluex.liquidbounce.config.ConfigSystem.deserializeValueGroup
import net.ccbluex.liquidbounce.config.gson.publicGson
import net.ccbluex.liquidbounce.config.gson.util.obj
import net.ccbluex.liquidbounce.config.gson.util.parseTree
import net.ccbluex.liquidbounce.config.gson.util.string
import net.ccbluex.liquidbounce.config.gson.util.toJsonArray
import net.ccbluex.liquidbounce.config.types.group.ValueGroup
import net.ccbluex.liquidbounce.event.events.NotificationEvent
import net.ccbluex.liquidbounce.features.global.GlobalSettingsInventory
import net.ccbluex.liquidbounce.features.module.ModuleManager
import net.ccbluex.liquidbounce.features.module.modules.render.ModuleClickGui
import net.ccbluex.liquidbounce.features.spoofer.SpooferManager
import net.ccbluex.liquidbounce.utils.inventory.InventoryConstraints
import net.ccbluex.liquidbounce.utils.client.MessageMetadata
import net.ccbluex.liquidbounce.utils.client.chat
import net.ccbluex.liquidbounce.utils.client.inGame
import net.ccbluex.liquidbounce.utils.client.markAsError
import net.ccbluex.liquidbounce.utils.client.mc
import net.ccbluex.liquidbounce.utils.client.notification
import net.ccbluex.liquidbounce.utils.client.protocolVersion
import net.ccbluex.liquidbounce.utils.client.regular
import net.ccbluex.liquidbounce.utils.client.selectProtocolVersion
import net.ccbluex.liquidbounce.utils.client.usesViaFabricPlus
import net.ccbluex.liquidbounce.utils.client.variable
import net.ccbluex.liquidbounce.utils.text.asPlainText
import net.ccbluex.liquidbounce.utils.text.dropPort
import net.ccbluex.liquidbounce.utils.text.plus
import net.ccbluex.liquidbounce.utils.text.rootDomain
import net.minecraft.ChatFormatting
import net.minecraft.network.chat.Style
import java.io.Reader
import java.io.Writer
import java.text.SimpleDateFormat
import java.util.Date

object AutoConfig {

    @Volatile
    var loadingNow = false
        set(value) {
            field = value

            // After completion of loading, sync ClickGUI
            if (!value) {
                ModuleClickGui.sync()
            }
        }

    var includeConfiguration = IncludeConfiguration.DEFAULT

    inline fun withLoading(block: () -> Unit) {
        loadingNow = true
        try {
            block()
        } finally {
            loadingNow = false
        }
    }

    /**
     * Configs longer than this many characters are rejected unread. Exported configs are below 1 MiB.
     */
    const val MAX_CONFIG_CHARS = 8 shl 20

    /**
     * Configs nesting objects and arrays deeper than this are rejected while parsing. Exported configs stay below 30.
     */
    const val MAX_CONFIG_DEPTH = 64

    /**
     * Deserialize module configurable from a reader
     */
    fun loadAutoConfig(
        reader: Reader,
        modules: Collection<ValueGroup> = []
    ) {
        loadAutoConfig(readAutoConfig(reader), modules)
    }

    /**
     * Reads an auto config from [reader] and closes it. Fails when it is longer than [MAX_CONFIG_CHARS] characters
     * or nests deeper than [MAX_CONFIG_DEPTH] levels.
     */
    fun readAutoConfig(reader: Reader): JsonObject {
        val text = reader.use { it.readLimited() }
        // Lunar Client ships Gson 2.11, which lacks JsonReader.setNestingLimit (Gson 2.12+),
        // so the depth is checked by hand
        val config = publicGson.newJsonReader(Reader.of(text)).use { it.parseTree() }
        require(config.depth() <= MAX_CONFIG_DEPTH) { "The config nests deeper than $MAX_CONFIG_DEPTH levels" }
        return config.asJsonObject
    }

    private fun JsonElement.depth(): Int {
        var deepest = 0
        val pending = ArrayDeque<Pair<JsonElement, Int>>()
        pending.add(this to 0)
        while (pending.isNotEmpty()) {
            val (element, depth) = pending.removeLast()
            val children = when {
                element.isJsonObject -> element.asJsonObject.entrySet().map { it.value }
                element.isJsonArray -> element.asJsonArray.toList()
                else -> continue
            }
            deepest = maxOf(deepest, depth + 1)
            children.forEach { pending.add(it to depth + 1) }
        }
        return deepest
    }

    private fun Reader.readLimited() = buildString {
        val buffer = CharArray(DEFAULT_BUFFER_SIZE)
        while (true) {
            val read = read(buffer)
            if (read == -1) {
                break
            }
            appendRange(buffer, 0, read)
            require(length <= MAX_CONFIG_CHARS) { "Config is larger than ${MAX_CONFIG_CHARS shr 20} MiB" }
        }
    }

    /**
     * Handles the data from a configurable, which might be an auto config and therefore has data which
     * should be displayed to the user.
     *
     * @param jsonObject The JSON object of the configurable
     * @see deserializeValueGroup
     */
    fun loadAutoConfig(
        jsonObject: JsonObject,
        modules: Collection<ValueGroup> = []
    ) {
        chat(metadata = MessageMetadata(prefix = false))
        chat("Auto Config".asPlainText(Style.EMPTY + ChatFormatting.LIGHT_PURPLE + ChatFormatting.BOLD))

        val name = jsonObject.string("name") ?: throw IllegalArgumentException("Auto Config has no name")
        when (name) {
            "autoconfig" -> {
                // Deserialize Module Configurable
                jsonObject.obj("modules")?.let { moduleObject ->
                    deserializeModuleValueGroup(moduleObject, modules)
                }

                // Deserialize Spoofer Configurable
                jsonObject.obj("spoofers")?.let { spooferObject ->
                    deserializeValueGroup(SpooferManager, spooferObject)
                }

                jsonObject.obj("inventory")?.let { inventoryObject ->
                    deserializeValueGroup(GlobalSettingsInventory, inventoryObject)
                }
            }
            "modules" -> deserializeModuleValueGroup(jsonObject, modules)
            else -> error("Unknown auto config type: $name")
        }

        // Auto Config
        printOutMetadata(jsonObject)
    }

    /**
     * Print out information from the auto config
     */
    private fun printOutMetadata(jsonObject: JsonObject) {
        val metadata = publicGson.fromJson(jsonObject, AutoConfigMetadata::class.java)

        val serverAddress = metadata.serverAddress
        if (serverAddress != null) {
            chat(
                regular("for server "),
                variable(serverAddress)
            )
        }

        val pName = metadata.protocolName
        val pVersion = metadata.protocolVersion

        if (pName != null && pVersion != null) {
            formatAutoConfigProtocolInfo(pVersion, pName)
        }

        val date = metadata.date
        val time = metadata.time
        val author = metadata.author
        val lbVersion = metadata.clientVersion
        val lbCommit = metadata.clientCommit

        if (date != null || time != null) {
            chat(
                regular("on "),
                variable(if (!date.isNullOrBlank()) "$date " else ""),
                variable(if (!time.isNullOrBlank()) time else "")
            )
        }

        if (author != null) {
            chat(
                regular("by "),
                variable(author)
            )
        }

        if (lbVersion != null) {
            chat(
                regular("with $CLIENT_NAME "),
                variable(lbVersion),
                regular(" "),
                variable(lbCommit ?: "")
            )
        }

        metadata.chat?.let { chatMessages ->
            for (messages in chatMessages) {
                chat(messages)
            }
        }
    }

    private fun formatAutoConfigProtocolInfo(pVersion: Int, pName: String) {
        // Check if the protocol is identical
        val (protocolName, protocolVersion) = protocolVersion

        // Give user notification about the protocol of the config and his current protocol.
        // If they are not identical, make the message red and bold to make it more visible.
        // If the protocol is identical, make the message green to make it more visible
        val matchesVersion = protocolVersion == pVersion

        chat(
            regular("for protocol "),
            variable("$pName $pVersion")
                .withStyle {
                    if (!matchesVersion) {
                        it.applyFormats(ChatFormatting.RED, ChatFormatting.BOLD)
                    } else {
                        it.applyFormat(ChatFormatting.GREEN)
                    }
                },
            regular(" and your current protocol is "),
            variable("$protocolName $protocolVersion")
        )

        if (!matchesVersion) {
            notification(
                "Auto Config",
                "The auto config was made for protocol $pName, " +
                    "but your current protocol is $protocolName",
                NotificationEvent.Severity.ERROR
            )

            if (usesViaFabricPlus) {
                if (inGame) {
                    chat(markAsError("Please reconnect to the server to apply the correct protocol."))
                } else {
                    selectProtocolVersion(pVersion)
                }
            } else {
                chat(markAsError("Please install ViaFabricPlus to apply the correct protocol."))
            }
        }
    }

    /**
     * Created an auto config, which stores the moduleConfigur
     *
     * With [modules] set, only those modules are written, and spoofers only with [includeSpoofers]. The inventory
     * settings go along with every module that clicks in the inventory.
     * Loading such a config leaves everything it does not name untouched.
     *
     * [marketplaceItemId] is the marketplace config the settings come from, kept so loading them back
     * can go on tracking it.
     */
    @Suppress("LongParameterList")
    fun serializeAutoConfig(
        writer: Writer,
        includeConfiguration: IncludeConfiguration = IncludeConfiguration.DEFAULT,
        autoSettingsType: AutoSettingsType = AutoSettingsType.RAGE,
        statusType: AutoSettingsStatusType = AutoSettingsStatusType.BYPASSING,
        modules: Collection<String>? = null,
        includeSpoofers: Boolean = modules == null,
        marketplaceItemId: Int? = null
    ) {
        this.includeConfiguration = includeConfiguration

        // Store the config
        val moduleTree = ConfigSystem.serializeValueGroup(ModuleManager.modulesConfig, publicGson)
        val spooferTree = ConfigSystem.serializeValueGroup(SpooferManager, publicGson)

        if (!moduleTree.isJsonObject || !spooferTree.isJsonObject) {
            error("Root element is not a json object")
        }

        if (modules != null) {
            val values = moduleTree.asJsonObject["value"].asJsonArray
            val kept = values.filter { it.asJsonObject["name"].asString in modules }
            moduleTree.asJsonObject.add("value", kept.toJsonArray())
        }

        val jsonObject = JsonObject()
        jsonObject.addProperty("name", "autoconfig")

        jsonObject.add("modules", moduleTree.asJsonObject)
        if (includeSpoofers) {
            jsonObject.add("spoofers", spooferTree.asJsonObject)
        }
        val clicksInventory = ModuleManager.modulesConfig.inner.any { module ->
            module is ValueGroup && (modules == null || module.name in modules) &&
                module.collectValueGroupsRecursively().any { it is InventoryConstraints }
        }
        if (clicksInventory) {
            jsonObject.add("inventory", ConfigSystem.serializeValueGroup(GlobalSettingsInventory, publicGson))
        }

        val author = mc.user.name

        val now = Date()
        val dateFormatter = SimpleDateFormat("dd/MM/yyyy")
        val timeFormatter = SimpleDateFormat("HH:mm:ss")
        val date = dateFormatter.format(now)
        val time = timeFormatter.format(now)

        val (protocolName, protocolVersion) = protocolVersion

        jsonObject.addProperty("author", author)
        jsonObject.addProperty("date", date)
        jsonObject.addProperty("time", time)
        jsonObject.addProperty("clientVersion", LiquidBounce.clientVersion)
        jsonObject.addProperty("clientCommit", LiquidBounce.clientCommit)
        mc.currentServer?.let {
            jsonObject.addProperty("serverAddress", it.ip.dropPort().rootDomain())
        }
        jsonObject.addProperty("protocolName", protocolName)
        jsonObject.addProperty("protocolVersion", protocolVersion)

        jsonObject.add("type", publicGson.toJsonTree(autoSettingsType))
        jsonObject.add("status", publicGson.toJsonTree(statusType))
        marketplaceItemId?.let { jsonObject.addProperty("marketplaceItemId", it) }

        writer.use {
            publicGson.toJson(jsonObject, it)
        }

        this.includeConfiguration = IncludeConfiguration.DEFAULT
    }

    /**
     * Deserialize module configurable from a JSON object
     */
    private fun deserializeModuleValueGroup(
        jsonObject: JsonObject,
        modules: Collection<ValueGroup> = []
    ) {
        // Deserialize full module configurable
        if (modules.isEmpty()) {
            deserializeValueGroup(ModuleManager.modulesConfig, jsonObject)
            return
        }

        modules.forEach { module ->
            val moduleValueGroup = ModuleManager.modulesConfig.inner.find { value ->
                value.name == module.name
            } as? ValueGroup ?: return@forEach

            val moduleElement = jsonObject["value"].asJsonArray.find { jsonElement ->
                jsonElement.asJsonObject["name"].asString == module.name
            } ?: return@forEach

            deserializeValueGroup(moduleValueGroup, moduleElement)
        }
    }

}
