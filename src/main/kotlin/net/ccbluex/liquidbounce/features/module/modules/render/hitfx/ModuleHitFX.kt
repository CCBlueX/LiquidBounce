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
package net.ccbluex.liquidbounce.features.module.modules.render.hitfx

import net.ccbluex.liquidbounce.config.types.group.ToggleableValueGroup
import net.ccbluex.liquidbounce.config.types.list.Tagged
import net.ccbluex.liquidbounce.event.events.AttackEntityEvent
import net.ccbluex.liquidbounce.event.events.PacketEvent
import net.ccbluex.liquidbounce.event.events.WorldRenderEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.render.drawTorus
import net.ccbluex.liquidbounce.render.engine.type.Color4b
import net.ccbluex.liquidbounce.render.renderEnvironment
import net.ccbluex.liquidbounce.render.withPositionRelativeToCamera
import net.ccbluex.liquidbounce.utils.math.Easing
import net.ccbluex.liquidbounce.utils.math.firstHit
import net.minecraft.SharedConstants
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.network.protocol.game.ClientboundSoundPacket
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.phys.Vec3
import org.joml.Quaternionf

object ModuleHitFX : ClientModule("HitFX", ModuleCategories.RENDER) {

    enum class Particle(override val tag: String) : Tagged {
        BLOOD("Blood"),
        FIRE("Fire"),
        HEART("Heart"),
        WATER("Water"),
        SMOKE("Smoke"),
        MAGIC("Magic"),
        CRITS("Crits"),
    }

    private val particles by multiEnumChoice("Particle", Particle.FIRE)
    private val particleAmount by intRange("ParticleAmount", 1..1, 1..20)

    private val otherSoundSet by multiEnumChoice("OtherSound", HitFXRegistry.POP)

    private val otherSound
        get() = otherSoundSet.randomOrNull()?.sounds?.randomOrNull()

    val selfSound
        get() = selfSoundSet.randomOrNull()?.sounds?.randomOrNull()

    private val selfSoundSet by multiEnumChoice("SelfSound", HitFXRegistry.BOYKISSER)

    private object Shockwave : ToggleableValueGroup(this, "Shockwave", false) {
        private val lifetime by int("Lifetime", 400, 100..2000, "ms")
        private val size by float("Size", 1.5f, 0.2f..5f)
        private val color by color("Color", Color4b.LIQUID_BOUNCE)

        private class Wave(val pos: Vec3, val rotation: Quaternionf, val spawnTime: Long)

        private val waves = ArrayList<Wave>()

        @Suppress("unused")
        private val attackHandler = handler<AttackEntityEvent> { event ->
            val box = event.entity.boundingBox
            val eye = player.eyePosition
            val reach = player.lookAngle.scale(eye.distanceTo(box.center) * 2.0)
            val pos = box.firstHit(eye, eye.add(reach)) ?: box.firstHit(eye, box.center) ?: box.center
            val facing = eye.subtract(pos).normalize().toVector3f()

            val rotation = Quaternionf().rotationTo(0f, 1f, 0f, facing.x, facing.y, facing.z)
            waves += Wave(pos, rotation, world.gameTime)
        }

        @Suppress("unused")
        private val renderHandler = handler<WorldRenderEvent> { event ->
            fun Wave.progress() = ((world.gameTime - spawnTime) + event.partialTicks) *
                SharedConstants.MILLIS_PER_TICK / lifetime

            waves.removeIf { it.progress() !in 0f..1f }

            event.renderEnvironment {
                for (wave in waves) {
                    val progress = wave.progress()
                    val spread = Easing.QUAD_OUT.transform(progress)

                    withPositionRelativeToCamera(wave.pos) {
                        poseStack.rotate(wave.rotation)
                        drawTorus(size * spread, size * 0.15f * (1f - progress), color, 0.85f)
                    }
                }
            }
        }
    }

    init {
        tree(Shockwave)
    }

    private var lastTargetId: Int? = null

    private val vanillaHitSounds = setOf(
        SoundEvents.ARROW_HIT_PLAYER,
        SoundEvents.PLAYER_ATTACK_NODAMAGE,
        SoundEvents.PLAYER_ATTACK_KNOCKBACK,
        SoundEvents.PLAYER_ATTACK_CRIT,
        SoundEvents.PLAYER_ATTACK_STRONG,
        SoundEvents.PLAYER_ATTACK_SWEEP,
        SoundEvents.PLAYER_ATTACK_WEAK,
        SoundEvents.SPEAR_HIT,
        SoundEvents.PLAYER_HURT,
    )

    @Suppress("unused")
    private val effectHandler = handler<PacketEvent> { event ->
        val packet = event.packet

        if (packet !is ClientboundSoundPacket) {
            return@handler
        }

        val source = packet.source
        val sound = packet.sound.value()

        // Cannot be from any living entity.
        if (source != SoundSource.PLAYERS && source != SoundSource.NEUTRAL && source != SoundSource.HOSTILE) {
            return@handler
        }

        if (sound !in vanillaHitSounds) {
            return@handler
        }

        val lastTarget = lastTargetId?.let { world.getEntity(it) as? LivingEntity } ?: return@handler
        if (!lastTarget.isAlive) {
            return@handler
        }

        val distanceToSq = lastTarget.distanceToSqr(packet.x, packet.y, packet.z)
        if (distanceToSq > 16.0) {
            return@handler
        }

        playEffect(lastTarget)
        otherSound?.let { sound ->
            mc.execute {
                world.playSeededSound(
                    player,
                    packet.x,
                    packet.y,
                    packet.z,
                    sound,
                    packet.source,
                    packet.volume,
                    packet.pitch,
                    packet.seed
                )
            }
            event.cancelEvent()
        }
        this.lastTargetId = null
    }

    @Suppress("unused")
    private val attackHandler = handler<AttackEntityEvent> { event ->
        val target = event.entity

        if (target is LivingEntity) {
            if (!target.isAlive) {
                return@handler
            }

            this.lastTargetId = target.id
        }
    }

    private fun playEffect(target: LivingEntity) = mc.execute {
        val particles = particles.ifEmpty { return@execute }
        repeat(particleAmount.random()) {
            when (particles.random()) {
                Particle.BLOOD -> world.addDestroyBlockEffect(
                    target.blockPosition().above(1),
                    Blocks.REDSTONE_BLOCK.defaultBlockState()
                )

                Particle.FIRE -> mc.particleEngine.createTrackingEmitter(target, ParticleTypes.LAVA)
                Particle.HEART -> mc.particleEngine.createTrackingEmitter(target, ParticleTypes.HEART)
                Particle.WATER -> mc.particleEngine.createTrackingEmitter(target, ParticleTypes.FALLING_WATER)
                Particle.SMOKE -> mc.particleEngine.createTrackingEmitter(target, ParticleTypes.SMOKE)
                Particle.MAGIC -> mc.particleEngine.createTrackingEmitter(target, ParticleTypes.ENCHANTED_HIT)
                Particle.CRITS -> mc.particleEngine.createTrackingEmitter(target, ParticleTypes.CRIT)
            }
        }
    }

}
