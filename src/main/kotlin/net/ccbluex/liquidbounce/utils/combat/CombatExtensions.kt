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
@file:Suppress("TooManyFunctions")

package net.ccbluex.liquidbounce.utils.combat

import it.unimi.dsi.fastutil.objects.ObjectDoubleImmutablePair
import it.unimi.dsi.fastutil.objects.ObjectDoublePair
import net.ccbluex.fastutil.component1
import net.ccbluex.fastutil.component2
import net.ccbluex.liquidbounce.config.types.list.ElementGroup
import net.ccbluex.liquidbounce.event.EventManager
import net.ccbluex.liquidbounce.event.events.AttackEntityEvent
import net.ccbluex.liquidbounce.features.addon.AddonApi
import net.ccbluex.liquidbounce.features.global.GlobalSettingsTarget
import net.ccbluex.liquidbounce.features.module.modules.combat.criticals.ModuleCriticals
import net.ccbluex.liquidbounce.features.module.modules.render.ModuleFreeCam
import net.ccbluex.liquidbounce.features.module.modules.render.ModuleFreeLook
import net.ccbluex.liquidbounce.utils.block.SwingMode
import net.ccbluex.liquidbounce.utils.client.interaction
import net.ccbluex.liquidbounce.utils.client.isOlderThanOrEqual1_8
import net.ccbluex.liquidbounce.utils.client.mc
import net.ccbluex.liquidbounce.utils.client.network
import net.ccbluex.liquidbounce.utils.client.player
import net.ccbluex.liquidbounce.utils.client.world
import net.ccbluex.liquidbounce.utils.entity.isWithinWorldBorder
import net.ccbluex.liquidbounce.utils.entity.squaredBoxedDistanceTo
import net.ccbluex.liquidbounce.utils.world.createLocalEntity
import net.ccbluex.liquidbounce.utils.world.getEntitiesInCube
import net.minecraft.client.CameraType
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.core.component.DataComponents
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.protocol.game.ServerboundAttackPacket
import net.minecraft.sounds.SoundEvents
import net.minecraft.world.InteractionHand
import net.minecraft.world.entity.AgeableMob
import net.minecraft.world.entity.Attackable
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.ExperienceOrb
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.MobCategory
import net.minecraft.world.entity.NeutralMob
import net.minecraft.world.entity.ai.attributes.Attributes
import net.minecraft.world.entity.ai.attributes.DefaultAttributes
import net.minecraft.world.entity.ambient.Bat
import net.minecraft.world.entity.animal.allay.Allay
import net.minecraft.world.entity.animal.fish.WaterAnimal
import net.minecraft.world.entity.decoration.ArmorStand
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.entity.monster.Enemy
import net.minecraft.world.entity.player.Player
import net.minecraft.world.entity.projectile.arrow.AbstractArrow
import net.minecraft.world.item.Item
import net.minecraft.world.item.Items
import net.minecraft.world.level.GameType
import net.minecraft.world.phys.Vec3
import java.util.function.Predicate

/**
 * Global target configurable
 *
 * Modules can have their own enemy configurable if required. If not, they should use this as default.
 * Global enemy configurable can be used to configure which entities should be considered as a target.
 *
 * This can be adjusted by the .target command and the panel inside the ClickGUI.
 */
@AddonApi
data class EntityTargetingInfo(val classification: EntityTargetClassification, val isFriend: Boolean) {
    companion object {
        @JvmField
        val DEFAULT = EntityTargetingInfo(EntityTargetClassification.TARGET, false)
    }
}

@AddonApi
enum class EntityTargetClassification {
    TARGET,
    INTERESTING,
    IGNORED
}

/**
 * Configurable to configure which entities and their state (like being dead) should be considered as a target
 */
enum class Targets(
    override val tag: String,
    override val icon: Item,
    val isCategory: Boolean = true,
) : ElementGroup {
    SELF("Self", Items.SPYGLASS, isCategory = false),
    PLAYERS("Players", Items.PLAYER_HEAD),
    HOSTILE("Hostile", Items.ZOMBIE_SPAWN_EGG),
    ANGERABLE("Angerable", Items.IRON_GOLEM_SPAWN_EGG),
    WATER_CREATURE("WaterCreature", Items.COD_SPAWN_EGG),
    PASSIVE("Passive", Items.COW_SPAWN_EGG),
    ARMOR_STAND("ArmorStand", Items.ARMOR_STAND),
    INVISIBLE("Invisible", Items.GLASS, isCategory = false),
    DEAD("Dead", Items.SKELETON_SKULL, isCategory = false),
    SLEEPING("Sleeping", Items.BED.red(), isCategory = false),
    FRIENDS("Friends", Items.POPPY, isCategory = false),
    TEAMMATES("Teammates", Items.LEATHER_CHESTPLATE, isCategory = false);
}

internal fun Set<Targets>.shouldAttack(entity: Entity, criteria: TargetCriteria? = null): Boolean {
    if (entity !is Attackable || entity === player || entity.hasPassenger(player)) {
        return false
    }

    val info = EntityTaggingManager.getTag(entity).targetingInfo

    return when {
        info.isFriend && Targets.FRIENDS !in this -> false
        info.classification === EntityTargetClassification.TARGET ->
            isInteresting(entity, info, criteria) && entity.isWithinWorldBorder
        else -> false
    }
}

internal fun Set<Targets>.shouldShow(entity: Entity, criteria: TargetCriteria? = null): Boolean {
    if (entity === player || entity.hasPassenger(player)) {
        return Targets.SELF in this &&
            (mc.options.cameraType !== CameraType.FIRST_PERSON || ModuleFreeCam.enabled || ModuleFreeLook.enabled)
    }

    val info = EntityTaggingManager.getTag(entity).targetingInfo

    return when {
        info.isFriend && Targets.FRIENDS !in this -> false
        info.classification !== EntityTargetClassification.IGNORED -> isInteresting(entity, info, criteria)
        else -> false
    }
}

/**
 * Check if an entity is considered a target
 */
@Suppress("CyclomaticComplexMethod", "ReturnCount")
private fun Set<Targets>.isInteresting(suspect: Entity, info: EntityTargetingInfo, criteria: TargetCriteria?): Boolean {
    // Check if the enemy is living and not dead (or ignore being dead)
    if (suspect !is LivingEntity || !(Targets.DEAD in this || suspect.isAlive)) {
        return false
    }

    // Check if enemy is invisible (or ignore being invisible)
    if (Targets.INVISIBLE !in this && suspect.isInvisible) {
        return false
    }

    // Check if enemy is sleeping (or ignore being sleeping)
    if (suspect is Player && (suspect === mc.player || suspect.isSleeping && Targets.SLEEPING !in this)) {
        return false
    }

    // Check if enemy is a player and should be considered as a target
    val category = suspect.targetCategory

    return category != null && category in this ||
        criteria?.lists(suspect.type) == true ||
        // Allow targeting friends even when Players is disabled, as long as Friends is enabled
        suspect is Player && info.isFriend && Targets.FRIENDS in this
}

internal val Entity.targetCategory
    get() = when (type.category) {
        MobCategory.MONSTER -> Targets.HOSTILE
        MobCategory.WATER_CREATURE, MobCategory.UNDERGROUND_WATER_CREATURE,
        MobCategory.WATER_AMBIENT, MobCategory.AXOLOTLS -> Targets.WATER_CREATURE
        else -> when (this) {
            is Player -> Targets.PLAYERS
            is ArmorStand -> Targets.ARMOR_STAND
            is Enemy -> Targets.HOSTILE
            is WaterAnimal -> Targets.WATER_CREATURE
            is AgeableMob, is Bat, is Allay -> Targets.PASSIVE
            is NeutralMob -> Targets.ANGERABLE
            else -> null
        }
    }

internal fun ClientLevel.targetCategories() = BuiltInRegistries.ENTITY_TYPE
    .filter(DefaultAttributes::hasSupplier)
    .mapNotNull { type -> runCatching { createLocalEntity(type) }.getOrNull()?.targetCategory?.let { type to it } }

// Extensions
@AddonApi
@JvmOverloads
fun Entity?.shouldBeShown(enemyConf: Set<Targets>? = null) = when {
    this == null -> false
    enemyConf == null -> GlobalSettingsTarget.visual.criteria.shouldShow(this)
    else -> enemyConf.shouldShow(this)
}

@AddonApi
@JvmOverloads
fun Entity?.shouldBeAttacked(enemyConf: Set<Targets>? = null) = when {
    this == null -> false
    enemyConf == null -> GlobalSettingsTarget.combat.criteria.shouldAttack(this)
    else -> enemyConf.shouldAttack(this)
}

/**
 * Mirrors the vanilla server-side invalid attack disconnect checks
 *
 * @see net.minecraft.server.network.ServerGamePacketListenerImpl.handleAttack
 */
private fun Entity.canBeAttackedWithVanillaPacket() =
    this !is ItemEntity &&
        this !is ExperienceOrb &&
        this !== player &&
        (this !is AbstractArrow || this.isAttackable)

/**
 * Find the best enemy in the current world in a specific range.
 */
@AddonApi
@JvmOverloads
fun ClientLevel.findEnemy(
    range: ClosedFloatingPointRange<Float>,
    enemyConf: Set<Targets>? = null
) = findEnemy(range.start, range.endInclusive, enemyConf)

/**
 * Find the best enemy in the current world in a specific range.
 */
@AddonApi
@JvmOverloads
fun ClientLevel.findEnemy(
    minRange: Float,
    maxRange: Float,
    enemyConf: Set<Targets>? = null
) = findEnemies(minRange, maxRange, enemyConf)
    .minByOrNull { (_, distSqr) -> distSqr }?.key()

@AddonApi
@JvmOverloads
fun ClientLevel.findEnemies(
    minRange: Float,
    maxRange: Float,
    enemyConf: Set<Targets>? = null
): List<ObjectDoublePair<Entity>> = findEnemies(minRange, maxRange) { it.shouldBeAttacked(enemyConf) }

internal fun ClientLevel.findEnemies(
    minRange: Float,
    maxRange: Float,
    shouldAttack: Predicate<Entity>,
): List<ObjectDoublePair<Entity>> {
    val minRangeSqr = minRange * minRange
    val maxRangeSqr = maxRange * maxRange
    val result = ArrayList<ObjectDoubleImmutablePair<Entity>>()

    for (entity in getEntitiesInCube(player.eyePosition, maxRange.toDouble(), shouldAttack)) {
        val distSqr = entity.squaredBoxedDistanceTo(player)
        if (distSqr in minRangeSqr..maxRangeSqr) {
            result += ObjectDoubleImmutablePair(entity, distSqr)
        }
    }

    return result
}

inline fun ClientLevel.getEntitiesBoxInRange(
    midPos: Vec3,
    range: Double,
    crossinline predicate: (Entity) -> Boolean = { true }
): MutableList<Entity> {
    val rangeSquared = range * range

    return getEntitiesInCube(midPos, range) {
        predicate(it) && it.squaredBoxedDistanceTo(midPos) <= rangeSquared
    }
}

/**
 * @see net.minecraft.client.Minecraft.startAttack
 * @return attacked or pierced
 */
@AddonApi
@Suppress("CognitiveComplexMethod")
@JvmOverloads
fun attackEntity(entity: Entity, swing: SwingMode, keepSprint: Boolean = false): Boolean {
    val itemStack = player.getItemInHand(InteractionHand.MAIN_HAND)
    val piercingWeapon = itemStack.get(DataComponents.PIERCING_WEAPON)

    // Minecraft introduced piercing weapons that have their own attack method.
    // You HAVE to look at the entity before attacking it.
    if (piercingWeapon != null && !interaction.isSpectator) {
        interaction.piercingAttack(itemStack.attackAnimation, piercingWeapon)
        return true
    }

    if (!entity.canBeAttackedWithVanillaPacket()
        || EventManager.callEvent(AttackEntityEvent(entity)).isCancelled) {
        return false
    }

    with(player) {
        // Swing before attacking (on 1.8)
        if (isOlderThanOrEqual1_8) {
            swing.attackSwing()
        }

        interaction.ensureHasSentCarriedItem()
        network.send(ServerboundAttackPacket(entity.id))

        if (keepSprint) {
            var genericAttackDamage =
                if (this.isAutoSpinAttack) {
                    this.autoSpinAttackDmg
                } else {
                    getAttributeValue(Attributes.ATTACK_DAMAGE).toFloat()
                }
            val damageSource = this.damageSources().playerAttack(this)
            var enchantAttackDamage = this.getEnchantedDamage(entity, genericAttackDamage,
                damageSource) - genericAttackDamage

            val attackCooldown = this.getAttackStrengthScale(0.5f)
            genericAttackDamage *= 0.2f + attackCooldown * attackCooldown * 0.8f
            enchantAttackDamage *= attackCooldown

            if (genericAttackDamage > 0.0f || enchantAttackDamage > 0.0f) {
                if (enchantAttackDamage > 0.0f) {
                    this.magicCrit(entity)
                }

                if (entity is LivingEntity && ModuleCriticals.wouldDoCriticalHit()) {
                    world.playSound(
                        null, x, y, z, SoundEvents.PLAYER_ATTACK_CRIT,
                        soundSource, 1.0f, 1.0f
                    )
                    crit(entity)
                }
            }
        } else {
            if (interaction.playerMode != GameType.SPECTATOR) {
                attack(entity)
            }
        }

        // Reset cooldown
        this.attackStrengthTicker = 0

        // Swing after attacking (on 1.9+)
        if (!isOlderThanOrEqual1_8) {
            swing.attackSwing()
        }
    }

    return true
}
