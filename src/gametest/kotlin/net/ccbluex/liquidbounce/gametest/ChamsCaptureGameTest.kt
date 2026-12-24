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

import com.mojang.blaze3d.vertex.PoseStack
import net.ccbluex.fastutil.enumSetOf
import net.ccbluex.gametest.harness.SingleplayerGameTest
import net.ccbluex.liquidbounce.config.types.group.ValueGroup
import net.ccbluex.liquidbounce.features.module.modules.render.ModuleChams
import net.ccbluex.liquidbounce.features.module.modules.render.ModuleFreeCam
import net.ccbluex.liquidbounce.gametest.harness.configure
import net.ccbluex.liquidbounce.gametest.harness.enable
import net.ccbluex.liquidbounce.gametest.harness.setting
import net.ccbluex.liquidbounce.gametest.restoring
import net.ccbluex.liquidbounce.utils.combat.Targets
import net.minecraft.client.renderer.entity.LivingEntityRenderer
import net.minecraft.resources.Identifier

/**
 * [ModuleChams] captures entity submissions only while the level's features are submitted, so submissions made
 * afterwards, such as shader shadow passes or held items, stay out of its storage.
 */
class ChamsCaptureGameTest : SingleplayerGameTest({
    context.restoring(ModuleChams, ModuleFreeCam) {
        enable(ModuleChams)
        enable(ModuleFreeCam)
        configure(
            ModuleChams.setting<Any>("CustomTargets") as ValueGroup,
            "Allow" to enumSetOf(Targets.SELF),
            "Enabled" to true,
        )
        awaitClient("Chams to be running") { ModuleChams.running }
        ticks(1)

        val (outside, inside) = client { mc ->
            val player = checkNotNull(mc.player)
            val renderer = mc.entityRenderDispatcher.getRenderer(player) as LivingEntityRenderer<*, *, *>
            val model = renderer.model
            val renderType = model.renderType(Identifier.withDefaultNamespace("textures/entity/player/wide/steve.png"))
            val state = mc.entityRenderDispatcher.extractEntity(player, 0f)
            val poseStack = PoseStack()

            ModuleChams.trackIfNeeded(renderType, player)
            val outside = ModuleChams.captureModel(model, state, poseStack, renderType, 0, 0, 0, null)

            val inside = try {
                ModuleChams.beginFrame()
                ModuleChams.trackIfNeeded(renderType, player)
                ModuleChams.captureModel(model, state, poseStack, renderType, 0, 0, 0, null)
            } finally {
                ModuleChams.beginFrame()
                ModuleChams.endCapture()
            }

            outside to inside
        }

        check(!outside) { "a submission after the capture window was captured into Chams" }
        check(inside) { "a submission inside the capture window was not captured" }
    }
})
