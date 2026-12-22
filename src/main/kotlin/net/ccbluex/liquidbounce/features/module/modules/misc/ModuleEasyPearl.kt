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
package net.ccbluex.liquidbounce.features.module.modules.misc

import net.ccbluex.agent.simulation.PositionExtrapolation
import net.ccbluex.liquidbounce.event.events.GameTickEvent
import net.ccbluex.liquidbounce.event.events.OverlayRenderEvent
import net.ccbluex.liquidbounce.event.events.PlayerInteractItemEvent
import net.ccbluex.liquidbounce.event.events.RotationUpdateEvent
import net.ccbluex.liquidbounce.event.events.WorldRenderEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.render.FULL_BOX
import net.ccbluex.liquidbounce.render.FontManager
import net.ccbluex.liquidbounce.render.drawBox
import net.ccbluex.liquidbounce.render.drawBoxSide
import net.ccbluex.liquidbounce.render.drawGradientSides
import net.ccbluex.liquidbounce.render.engine.font.HorizontalAnchor
import net.ccbluex.liquidbounce.render.engine.font.VerticalAnchor
import net.ccbluex.liquidbounce.render.engine.type.Color4b
import net.ccbluex.liquidbounce.render.renderEnvironment
import net.ccbluex.liquidbounce.render.withPositionRelativeToCamera
import net.ccbluex.liquidbounce.utils.aiming.RotationManager
import net.ccbluex.liquidbounce.utils.aiming.RotationTarget
import net.ccbluex.liquidbounce.utils.aiming.RotationsValueGroup
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.aiming.projectiles.ProjectileSurface
import net.ccbluex.liquidbounce.utils.aiming.projectiles.SituationalProjectileAngleCalculator
import net.ccbluex.liquidbounce.utils.block.state
import net.ccbluex.liquidbounce.utils.client.chat
import net.ccbluex.liquidbounce.utils.client.markAsError
import net.ccbluex.liquidbounce.utils.entity.rotation
import net.ccbluex.liquidbounce.utils.inventory.HotbarItemSlot
import net.ccbluex.liquidbounce.utils.inventory.Slots
import net.ccbluex.liquidbounce.utils.inventory.useHotbarSlotOrOffhand
import net.ccbluex.liquidbounce.utils.kotlin.Priority
import net.ccbluex.liquidbounce.utils.math.toBlockPos
import net.ccbluex.liquidbounce.utils.math.toFixed
import net.ccbluex.liquidbounce.utils.render.WorldToScreen
import net.ccbluex.liquidbounce.utils.render.trajectory.TrajectoryDescriptor
import net.ccbluex.liquidbounce.utils.render.trajectory.TrajectoryInfo
import net.ccbluex.liquidbounce.utils.text.withFormat
import net.minecraft.core.Direction
import net.minecraft.world.entity.EntityDimensions
import net.minecraft.world.item.Items
import net.minecraft.world.level.block.RenderShape
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3

/**
 * EasyPearl module
 *
 * Throw pearl to where you are looking at.
 */
object ModuleEasyPearl :
    ClientModule("EasyPearl", ModuleCategories.MISC, aliases = listOf("PearlHelper", "PearlAssist", "PearlTP")) {
    private val reachableCheck by boolean("ReachableCheck", true)
    private val rotation = tree(RotationsValueGroup(this))

    private val showDistance by boolean("ShowDistance", true)

    private var targetPosition: Vec3? = null

    private val fontRenderer get() = FontManager.FONT_RENDERER

    var currentTargetRotation : Rotation? = null
        private set

    private val enderPearlSlot: HotbarItemSlot?
        get() = Slots.OffhandWithHotbar.findSlot(Items.ENDER_PEARL)

    override fun onDisabled() {
        currentTargetRotation = null
        super.onDisabled()
    }

    /**
     * Handler throw pearl by player self.
     */
    @Suppress("unused")
    private val interactItemHandler = handler<PlayerInteractItemEvent> { event ->
        if (!isHoldingPearl() || !mc.options.keyUse.isDown) {
            return@handler
        }

        val hitResult = getPositionPlayerLookAt()
        // While reachable check is enabled, we will check if the player
        // is looking at a block father than pearl can reach
        val aim = aimAt(hitResult.location)
        if (reachableCheck && aim == null
            && hitResult.type != HitResult.Type.MISS) {
            chat(markAsError(message("noInReachWarning")))
            event.cancelEvent()
            targetPosition = null
            return@handler
        }

        // check if we are rotating to the target position correctly
        if (aim == null || aim.isMetByServer) {
            targetPosition = null
        } else {
            targetPosition = hitResult.location
            event.cancelEvent()
        }
    }

    @Suppress("unused")
    private val rotationHandler = handler<RotationUpdateEvent> {
        /**
         * handler for rotation update event,and rotate to the target rotation
         */
        val aim = aimAt(targetPosition ?: return@handler)
        if (aim == null) {
            targetPosition = null
            return@handler
        }

        RotationManager.setRotationTarget(
            aim,
            Priority.IMPORTANT_FOR_PLAYER_LIFE,
            this@ModuleEasyPearl,
        )
    }

    @Suppress("unused")
    private val tickHandler = handler<GameTickEvent> {
        /**
         * handler for tick event,and check if we are rotating to the target rotation correctly,if yes,throw the pearl
         */
        val aim = targetPosition?.let(::aimAt)
        currentTargetRotation = aim?.rotation(otherwise = player.rotation) ?: return@handler

        if (aim.isMetByServer) {
            useHotbarSlotOrOffhand(
                enderPearlSlot ?: return@handler,
                0,
                currentTargetRotation!!.yaw,
                currentTargetRotation!!.pitch,
            )
            targetPosition = null
            currentTargetRotation = null
        }
    }

    /**
     * handler for world render event,and render the target position
     */
    @Suppress("unused")
    private val worldRenderHandler = handler<WorldRenderEvent> { event ->
        if (!isHoldingPearl()) {
            return@handler
        }

        val pos = getPositionPlayerLookAt(event.partialTicks)?.location ?: return@handler
        val blockPos = pos.toBlockPos()
        val state = blockPos.state ?: return@handler

        event.renderEnvironment {
            val color = targetColor(pos)

            val baseColor = color.with(a = 50)
            val transparentColor = baseColor.with(a = 0)
            val outlineColor = color.with(a = 200)

            withPositionRelativeToCamera(blockPos) {
                if (state.renderShape != RenderShape.MODEL && state.isAir) {
                    drawBoxSide(
                        FULL_BOX,
                        Direction.DOWN,
                        baseColor,
                        outlineColor,
                    )
                    drawGradientSides(0.7, baseColor, transparentColor, FULL_BOX)
                } else {
                    drawBox(
                        FULL_BOX,
                        baseColor,
                        outlineColor,
                    )
                }
            }
        }
    }

    @Suppress("unused")
    private val overlayRenderHandler = handler<OverlayRenderEvent> { event ->
        if (!isHoldingPearl() || !showDistance) {
            return@handler
        }

        val pos = getPositionPlayerLookAt(event.tickDelta)?.location ?: return@handler
        pos.toBlockPos().state ?: return@handler

        val screenPos = WorldToScreen.calculateScreenPos(
            pos.add(0.0, player.eyeHeight.toDouble(), 0.0)
        ) ?: return@handler
        val distanceText = "${player.position().distanceTo(pos).toFixed(1)}m".withFormat()
        val fontRenderer = fontRenderer

        with(event.context) {
            pose().pushMatrix()
            pose().translate(screenPos.x, screenPos.y)
            pose().scale(fontRenderer.scaleToVanillaFont)

            fontRenderer.draw(distanceText) {
                this.color = targetColor(pos)
                horizontalAnchor = HorizontalAnchor.CENTER
                verticalAnchor = VerticalAnchor.MIDDLE
                shadow = true
            }

            pose().popMatrix()
        }
    }

    private fun isHoldingPearl() =
        player.mainHandItem.item == Items.ENDER_PEARL || player.offhandItem.item == Items.ENDER_PEARL

    private fun targetColor(pos: Vec3) =
        if (aimAt(pos) != null) {
            Color4b(0x20, 0xC2, 0x06)
        } else {
            Color4b(0xD7, 0x09, 0x09)
        }

    private fun aimAt(targetPosition: Vec3): RotationTarget? {
        val landing = ProjectileSurface(AABB.ofSize(targetPosition, 2.0, 2.0, 2.0), TrajectoryDescriptor.ENDER_PEARL)
        val aim = getTargetRotation(targetPosition)?.takeIf { landing.isHitBy(player.eyePosition, it) } ?: return null
        return rotation.toRotationTarget(aim, surface = landing)
    }

    /**
     * get the position player look at
     * @return the position player look at
     */
    private fun getPositionPlayerLookAt(partialTicks: Float = 0f) =
        player.pick(1000.0, partialTicks, !player.isUnderWater)

    /**
     * get the target rotation for the target position
     * @param targetPosition the target position
     * @return the target rotation for the target position
     */
    private fun getTargetRotation(targetPosition: Vec3): Rotation? =
        SituationalProjectileAngleCalculator.calculateAngleFor(
            TrajectoryInfo.GENERIC,
            sourcePos = player.eyePosition,
            targetPosFunction = PositionExtrapolation.constant(targetPosition),
            targetShape = EntityDimensions.fixed(1.0F, 0.0F),
        )
}
