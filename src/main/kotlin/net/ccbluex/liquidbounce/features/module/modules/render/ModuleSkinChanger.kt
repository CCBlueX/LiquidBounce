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
@file:OptIn(FlowPreview::class)

package net.ccbluex.liquidbounce.features.module.modules.render

import com.mojang.authlib.GameProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.ccbluex.liquidbounce.LiquidBounce
import net.ccbluex.liquidbounce.api.core.HttpClient
import net.ccbluex.liquidbounce.api.core.ioScope
import net.ccbluex.liquidbounce.api.core.renderScope
import net.ccbluex.liquidbounce.api.thirdparty.lookupUuidByName
import net.ccbluex.liquidbounce.api.thirdparty.mojang.model.ChangeSkinRequest
import net.ccbluex.liquidbounce.api.thirdparty.mojang.service.MinecraftServicesApi
import net.ccbluex.liquidbounce.config.gson.serializer.minecraft.accountType
import net.ccbluex.liquidbounce.config.types.group.Mode
import net.ccbluex.liquidbounce.config.types.group.ModeValueGroup
import net.ccbluex.liquidbounce.config.types.list.Tagged
import net.ccbluex.liquidbounce.event.events.SessionEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.account.AccountService
import net.ccbluex.liquidbounce.features.account.SessionWithService
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.utils.client.OkHttpUtils.asRequestBody
import net.ccbluex.liquidbounce.utils.client.OkHttpUtils.toRequestBody
import net.ccbluex.liquidbounce.utils.client.chat
import net.ccbluex.liquidbounce.utils.render.readNativeImage
import net.ccbluex.liquidbounce.utils.render.registerAndClose
import net.minecraft.client.multiplayer.PlayerInfo
import net.minecraft.client.player.AbstractClientPlayer
import net.minecraft.core.ClientAsset
import net.minecraft.core.UUIDUtil
import net.minecraft.world.entity.player.PlayerModelType
import net.minecraft.world.entity.player.PlayerSkin
import okhttp3.MultipartBody
import retrofit2.HttpException
import java.io.File
import java.io.IOException
import java.util.concurrent.CancellationException
import java.util.function.Supplier
import kotlin.time.Duration.Companion.seconds

object ModuleSkinChanger : ClientModule("SkinChanger", ModuleCategories.RENDER) {

    /**
     * Changes the player model by forcefully modifying
     * [AbstractClientPlayer.getSkin],
     * as PlayerListEntry is unreliable on some servers.
     */
    private val allowMixinAbstractClientPlayerEntity by boolean("ForceOverride", false)

    private val uploadSkin = boolean("UploadSkin", false)

    private val mode = choices("Mode", 0) {
        arrayOf(SkinProvider.OtherPlayer, SkinProvider.LocalFile)
    }

    private val DEBOUNCE_DURATION = 3.seconds

    private val uploadSkinFlow = MutableSharedFlow<Unit>(
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    init {
        ioScope.launch {
            // rapid triggers (typing a name, switching mode) collapse into one upload
            uploadSkinFlow.debounce(DEBOUNCE_DURATION).filter { canUploadSkin() }.collectLatest {
                logger.info("Uploading skin...")
                mode.activeMode.uploadSkin()
            }
        }

        uploadSkin.onChanged { if (it) triggerUpload() }
        mode.onChanged { triggerUpload() }
    }

    private suspend fun waitUntilInGame() {
        while (!inGame) {
            delay(1.seconds)
        }
    }

    private inline fun <T> Flow<T>.debounceUntilInGame(crossinline action: suspend (T) -> Unit) {
        renderScope.launch {
            this@debounceUntilInGame.debounce(DEBOUNCE_DURATION).collectLatest {
                waitUntilInGame()
                try {
                    action(it)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (this@ModuleSkinChanger.running) {
                        chat("Unable to load custom skin because: ${e.message} (${e.javaClass.simpleName})")
                    }
                    logger.error("Unable to load custom skin", e)
                }
            }
        }
    }

    private sealed class SkinProvider(name: String) : Mode(name) {
        final override val parent: ModeValueGroup<*>
            get() = mode

        abstract val skinTextures: Supplier<PlayerSkin>?

        abstract suspend fun uploadSkin()

        object OtherPlayer : SkinProvider("Online") {
            private val username = text("Username", "LiquidBounce")

            init {
                username.asStateFlow().debounceUntilInGame { username ->
                    skinTextures = textureSupplier(username)

                    triggerUpload()
                }
            }

            override var skinTextures: Supplier<PlayerSkin>? = null

            private suspend fun textureSupplier(username: String): Supplier<PlayerSkin> {
                val profile = withContext(Dispatchers.IO) {
                    val uuid = lookupUuidByName(username) ?: UUIDUtil.createOfflinePlayerUUID(username)
                    mc.services.sessionService.fetchProfile(uuid, false)?.profile
                        ?: GameProfile(uuid, username)
                }

                return PlayerInfo.createSkinLookup(profile)
            }

            override suspend fun uploadSkin() {
                val uuid = lookupUuidByName(username.get()) ?: return

                val profile = withContext(Dispatchers.IO) {
                    mc.services.sessionService.fetchProfile(uuid, false)
                } ?: return

                val skinTexture = mc.services.sessionService.getTextures(profile.profile).skin ?: return
                val variant = if (skinTexture.getMetadata("model") == "slim") {
                    PlayerModelType.SLIM
                } else {
                    PlayerModelType.WIDE
                }

                request {
                    changeSkin(ChangeSkinRequest(variant.variant, skinTexture.url))
                }
            }
        }

        object LocalFile : SkinProvider("File"), ClientAsset.Texture {
            val image = file("Image", supportedExtensions = ["png"])

            private val skinType by enumChoice("Model", ModelChoice.WIDE)

            private val identifier = LiquidBounce.identifier("skin-changer-from-file")

            override fun id() = identifier

            override fun texturePath() = identifier

            private enum class ModelChoice(
                override val tag: String,
                val type: PlayerModelType,
            ) : Tagged {
                SLIM("Slim", PlayerModelType.SLIM),
                WIDE("Default", PlayerModelType.WIDE),
            }

            override val skinTextures = Supplier {
                PlayerSkin(
                    this, // body
                    null, // cape
                    null, // elytra
                    skinType.type,
                    false,
                )
            }

            init {
                image.asStateFlow().filter { it.isFile && it.canRead() }.debounceUntilInGame { file ->
                    // New texture will replace the old one
                    val nativeImage = withContext(Dispatchers.IO) {
                        file.readNativeImage()
                    }

                    withContext(Dispatchers.Main) {
                        nativeImage.registerAndClose(identifier)
                    }

                    triggerUpload()
                }
            }

            override suspend fun uploadSkin() {
                val file = image.get()
                if (!file.isFile || !file.canRead()) {
                    return
                }

                request {
                    uploadSkin(
                        toRequestBody(skinType.type.variant, HttpClient.MediaTypes.TEXT_PLAIN),
                        MultipartBody.Part.createFormData(
                            name = "file",
                            filename = "skin.png",
                            body = asRequestBody(file, HttpClient.MediaTypes.IMAGE_PNG)
                        )
                    )
                }
            }
        }
    }

    private val PlayerModelType.variant
        get() = when (this) {
            PlayerModelType.WIDE -> "classic"
            PlayerModelType.SLIM -> "slim"
        }

    val skinTextures: Supplier<PlayerSkin>? get() = mode.activeMode.skinTextures

    fun fileOf(texture: ClientAsset.Texture): File? =
        SkinProvider.LocalFile.image.get().takeIf { texture === SkinProvider.LocalFile }

    @JvmStatic
    fun shouldApplyChanges(): Boolean =
        running && allowMixinAbstractClientPlayerEntity

    @Suppress("unused")
    private val sessionHandler = handler<SessionEvent> {
        triggerUpload()
    }

    override suspend fun enabledEffect() {
        triggerUpload()
    }

    private fun triggerUpload() {
        uploadSkinFlow.tryEmit(Unit)
    }

    private inline fun request(block: MinecraftServicesApi.() -> Unit) {
        try {
            HttpClient.mojangApiClient.mcServicesApi.block()
        } catch (e: HttpException) {
            logger.error("Failed to upload skin: ${e.code()} ${e.message()}", e)
        } catch (e: IOException) {
            logger.error("Failed to upload skin", e)
        }
    }

    private fun canUploadSkin(): Boolean {
        if (!running || !uploadSkin.get() || mc.user.accountType == "legacy") {
            return false
        }

        // Uploading goes to Mojang with the session's access token, which a custom authentication
        // endpoint's token is not valid for.
        if (SessionWithService.getService(mc.user) == AccountService.THEALTENING) {
            logger.info("Skipped skin upload as custom authentication endpoint is used")
            return false
        }

        return true
    }
}
