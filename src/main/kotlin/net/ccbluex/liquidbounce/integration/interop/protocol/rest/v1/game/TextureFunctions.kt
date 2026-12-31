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

package net.ccbluex.liquidbounce.integration.interop.protocol.rest.v1.game

import io.ktor.http.ContentType
import io.ktor.http.defaultForFilePath
import io.ktor.http.HttpHeaders
import io.ktor.server.response.header
import io.ktor.server.response.respondOutputStream
import io.ktor.server.response.respondBytes
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.route
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.future.await
import kotlinx.coroutines.withContext
import net.ccbluex.liquidbounce.LiquidBounce
import net.ccbluex.liquidbounce.integration.interop.badRequest
import net.ccbluex.liquidbounce.integration.interop.internalServerError
import net.ccbluex.liquidbounce.integration.interop.protocol.rest.v1.respondImage
import net.ccbluex.liquidbounce.integration.interop.protocol.rest.v1.respondResource
import net.ccbluex.liquidbounce.integration.interop.serviceUnavailable
import net.ccbluex.liquidbounce.render.atlas.AtlasLookup
import net.ccbluex.liquidbounce.render.atlas.EntityImageAtlas
import net.ccbluex.liquidbounce.render.atlas.ItemImageAtlas
import net.ccbluex.liquidbounce.utils.client.mc
import net.ccbluex.liquidbounce.utils.client.world
import net.ccbluex.liquidbounce.utils.render.toNativeImage
import net.minecraft.client.renderer.texture.TextureResources
import net.minecraft.client.resources.DefaultPlayerSkin
import net.minecraft.resources.Identifier
import java.util.UUID
import kotlin.jvm.optionals.getOrNull

// GET /api/v1/client/resource
//
// `resources/<namespace>/<path>` from the class path (the client's or an add-on's jar) comes first,
// then Minecraft's resources.
private fun Route.getResource() = get {
    val identifier = call.queryParameters["id"]
        ?: call.badRequest("Missing identifier parameter")
    val minecraftIdentifier = Identifier.tryParse(identifier)
        ?: call.badRequest("Invalid identifier $identifier")
    val contentType = ContentType.defaultForFilePath(minecraftIdentifier.path)

    val bundled = minecraftIdentifier.takeUnless { ".." in it.path }?.let {
        LiquidBounce::class.java.classLoader.getResource("resources/${it.namespace}/${it.path}")
    }
    if (bundled != null) {
        call.respondOutputStream(contentType) { bundled.openStream().use { it.transferTo(this) } }
        return@get
    }

    call.respondResource(mc.resourceManager.getResourceOrThrow(minecraftIdentifier), contentType)
}

// GET /api/v1/client/resource/itemTexture
private fun Route.getItemTexture() = getAtlasTexture("/itemTexture", "Item", ItemImageAtlas::getItemImage)

private fun Route.getEntityTexture() = getAtlasTexture("/entityTexture", "Entity", EntityImageAtlas::getEntityImage)

private fun Route.getAtlasTexture(path: String, label: String, lookup: (Identifier) -> AtlasLookup) = get(path) {
    val identifier = call.queryParameters["id"]
        ?: call.badRequest("Missing identifier parameter")
    val minecraftIdentifier = Identifier.tryParse(identifier)
        ?: call.badRequest("Invalid identifier $identifier")

    when (val result = lookup(minecraftIdentifier)) {
        is AtlasLookup.Found -> call.respondBytes(result.bytes, ContentType.Image.PNG)
        AtlasLookup.Missing -> call.badRequest("$label image not found")
        AtlasLookup.NotReady -> {
            call.response.header(HttpHeaders.RetryAfter, 5)
            call.serviceUnavailable("$label atlas not available yet")
        }
    }
}

// GET /api/v1/client/resource/effectTexture
private fun Route.getEffectTexture() = get("/effectTexture") {
    val identifier = call.queryParameters["id"]
        ?: call.badRequest("Missing identifier parameter")
    val minecraftIdentifier = Identifier.tryParse(identifier)
        ?: call.badRequest("Invalid identifier $identifier")

    val textureId = Identifier.withDefaultNamespace("textures/mob_effect/${minecraftIdentifier.path}.png")

    val resource = mc.resourceManager.getResource(textureId).getOrNull()
        ?: call.badRequest("Mob effect texture of $minecraftIdentifier not found")

    call.respondResource(resource, ContentType.Image.PNG)
}

// GET /api/v1/client/resource/skin
private fun Route.getSkin() = get("/skin") {
    val uuid = call.queryParameters["uuid"]?.let { UUID.fromString(it) }
        ?: call.badRequest("Missing UUID parameter")
    val skinTextures = withContext(Dispatchers.Main) { world.players().find { it.uuid == uuid }?.skin }
        ?: DefaultPlayerSkin.get(uuid)
    val bodyTexturePath = skinTextures.body.texturePath()
    val resource = mc.resourceManager.getResource(bodyTexturePath).getOrNull()
    if (resource != null) {
        call.respondResource(resource, ContentType.Image.PNG)
        return@get
    }

    val nativeImage = withContext(Dispatchers.Main) {
        val resources = mc.textureManager.getTexture(bodyTexturePath) as? TextureResources
            ?: call.internalServerError("Texture not found")
        resources.texture.toNativeImage(shouldFlipY = false)
    }.await()
    try {
        call.respondImage(nativeImage)
    } finally {
        nativeImage.close()
    }
}

internal fun Route.textureRoutes() = route("/resource") {
    getResource()
    getItemTexture()
    getEffectTexture()
    getEntityTexture()
    getSkin()
}
