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

package net.ccbluex.liquidbounce.utils.entity

import net.ccbluex.agent.simulation.SimulatedInput
import net.ccbluex.agent.simulation.SimulatedPlayer
import net.ccbluex.liquidbounce.features.addon.AddonApi
import net.ccbluex.liquidbounce.features.module.modules.movement.ModuleFreeze
import net.ccbluex.liquidbounce.interfaces.ClientInputAddition
import net.ccbluex.liquidbounce.interfaces.LocalPlayerAddition
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.block.DIRECTIONS_EXCLUDING_UP
import net.ccbluex.liquidbounce.utils.block.isBlastResistant
import net.ccbluex.liquidbounce.utils.block.raycast
import net.ccbluex.liquidbounce.utils.block.withoutShapeChanges
import net.ccbluex.liquidbounce.utils.client.isBlocksAttacksExisting
import net.ccbluex.liquidbounce.utils.client.isOlderThan1_21
import net.ccbluex.liquidbounce.utils.client.isOlderThanOrEqual1_8
import net.ccbluex.liquidbounce.utils.client.mc
import net.ccbluex.liquidbounce.utils.client.player
import net.ccbluex.liquidbounce.utils.client.world
import net.ccbluex.liquidbounce.utils.item.getEnchantment
import net.ccbluex.liquidbounce.utils.item.isSword
import net.ccbluex.liquidbounce.utils.math.copy
import net.ccbluex.liquidbounce.utils.math.fma
import net.ccbluex.liquidbounce.utils.math.intersects
import net.ccbluex.liquidbounce.utils.math.minus
import net.ccbluex.liquidbounce.utils.movement.DirectionalInput
import net.ccbluex.liquidbounce.utils.movement.findEdgeCollision
import net.ccbluex.liquidbounce.utils.world.anyMatched
import net.minecraft.SharedConstants
import net.minecraft.client.player.ClientInput
import net.minecraft.client.player.LocalPlayer
import net.minecraft.core.BlockPos
import net.minecraft.core.Holder
import net.minecraft.core.Position
import net.minecraft.core.Vec3i
import net.minecraft.core.component.DataComponents
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket
import net.minecraft.network.protocol.game.ServerboundMoveVehiclePacket
import net.minecraft.server.level.ServerLevel
import net.minecraft.tags.DamageTypeTags
import net.minecraft.util.Mth
import net.minecraft.world.Difficulty
import net.minecraft.world.InteractionHand
import net.minecraft.world.damagesource.DamageSource
import net.minecraft.world.effect.MobEffect
import net.minecraft.world.effect.MobEffects
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.ai.attributes.Attributes
import net.minecraft.world.entity.boss.enderdragon.EndCrystal
import net.minecraft.world.entity.item.PrimedTnt
import net.minecraft.world.entity.monster.Creeper
import net.minecraft.world.entity.player.Input
import net.minecraft.world.entity.player.Player
import net.minecraft.world.entity.projectile.arrow.AbstractArrow
import net.minecraft.world.entity.vehicle.minecart.MinecartTNT
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.ItemUseAnimation
import net.minecraft.world.item.ShieldItem
import net.minecraft.world.item.component.UseEffects
import net.minecraft.world.item.enchantment.Enchantments
import net.minecraft.world.level.ClipContext
import net.minecraft.world.level.Explosion
import net.minecraft.world.level.GameType
import net.minecraft.world.level.Level
import net.minecraft.world.level.ServerExplosion
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.MagmaBlock
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec2
import net.minecraft.world.phys.Vec3
import net.minecraft.world.phys.shapes.EntityCollisionContext
import net.minecraft.world.scores.DisplaySlot
import java.lang.Math.fma
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

// Copied from 1.21.4
val Entity.isInsideWaterOrBubbleColumn: Boolean
    get() = this.isInWater || this.inBlockState.`is`(Blocks.BUBBLE_COLUMN)

inline var ClientInput.movementForward: Float
    get() = moveVector.y
    set(value) {
        (this as ClientInputAddition).`liquid_bounce$setMovementInput`(moveVector.copy(y = value))
    }

inline var ClientInput.movementSideways: Float
    get() = moveVector.x
    set(value) {
        (this as ClientInputAddition).`liquid_bounce$setMovementInput`(moveVector.copy(x = value))
    }

val LivingEntity.handItems: Array<ItemStack>
    get() = arrayOf(mainHandItem, offhandItem)

val LivingEntity.armorItems: Array<ItemStack>
    get() = arrayOf(
        getItemBySlot(EquipmentSlot.FEET),
        getItemBySlot(EquipmentSlot.LEGS),
        getItemBySlot(EquipmentSlot.CHEST),
        getItemBySlot(EquipmentSlot.HEAD),
    )

// Copied from 1.21.4 END

/**
 * Mirrors the blocking-angle and bypass checks from
 * `net.minecraft.world.entity.LivingEntity#applyItemBlocking`.
 *
 * @see net.minecraft.world.entity.LivingEntity#applyItemBlocking
 */
@JvmOverloads
fun LivingEntity.blockedByShield(source: DamageSource, damageAmount: Float = 1.0F): Boolean =
    getBlockedDamage(source, damageAmount) > 0.0F

/**
 * Mirrors the client-computable part of `net.minecraft.world.entity.LivingEntity#applyItemBlocking`.
 *
 * @see net.minecraft.world.entity.LivingEntity#applyItemBlocking
 */
private fun LivingEntity.getBlockedDamage(source: DamageSource, damageAmount: Float): Float {
    if (damageAmount <= 0.0F) {
        return 0.0F
    }

    val itemStack = itemBlockingWith ?: return 0.0F
    val blocksAttacks = itemStack[DataComponents.BLOCKS_ATTACKS] ?: return 0.0F

    if (blocksAttacks.bypassedBy().orElse(null)?.contains(source.typeHolder()) ?: false) {
        return 0.0F
    }

    val entity = source.directEntity
    if (entity is AbstractArrow && entity.pierceLevel > 0.toByte()) {
        return 0.0F
    }

    val horizontalAngle = source.sourcePosition?.let { sourcePosition ->
        val viewVector = Entity.calculateViewVector(0.0F, yHeadRot)
        val sourceDirection = sourcePosition
            .subtract(position())
            .copy(y = 0.0)
            .normalize()
        acos(sourceDirection.dot(viewVector))
    } ?: Math.PI

    return blocksAttacks.resolveBlockedDamage(source, damageAmount, horizontalAngle)
}

val Entity.netherPosition: Vec3
    get() = if (this.level().dimension() == Level.NETHER) {
        Vec3(x, y, z)
    } else {
        Vec3(x / 8.0, y, z / 8.0)
    }

@AddonApi
val LocalPlayer.moving
    get() = input.moveVector != Vec2.ZERO

val ClientInput.untransformed: Input
    get() = (this as ClientInputAddition).`liquid_bounce$getUntransformed`()

val ClientInput.initial: Input
    get() = (this as ClientInputAddition).`liquid_bounce$getInitial`()

val Player.ping: Int
    get() = mc.connection?.getPlayerInfo(uuid)?.latency ?: 0

val Entity.lag: Double
    get() {
        if (this === player) {
            return 0.0
        }

        val sendDelay = if (this is Player) 0 else 1
        return type.updateInterval() + sendDelay + player.ping / SharedConstants.MILLIS_PER_TICK.toDouble()
    }

/**
 * @see Entity.getDisplayName
 */
val Entity.simpleDisplayName
    get() = this.team?.getFormattedName(this.name) ?: this.name

val InteractionHand.opposite: InteractionHand
    get() = if (this === InteractionHand.MAIN_HAND) InteractionHand.OFF_HAND else InteractionHand.MAIN_HAND

fun GameType.shortName(): String = when (this) {
    GameType.SURVIVAL -> "S"
    GameType.CREATIVE -> "C"
    GameType.ADVENTURE -> "A"
    GameType.SPECTATOR -> "S"
}

val LocalPlayer.airTicks: Int
    get() = (this as LocalPlayerAddition).`liquid_bounce$getAirTicks`()

val LocalPlayer.onGroundTicks: Int
    get() = (this as LocalPlayerAddition).`liquid_bounce$getOnGroundTicks`()

/**
 * Check if the attack speed is below 1 tick. If so, we have a cooldown.
 */
val LocalPlayer.hasCooldown: Boolean
    get() = !isOlderThanOrEqual1_8 && this.getAttributeValue(Attributes.ATTACK_SPEED) < 20.0

@JvmOverloads
fun LocalPlayer.getMovementDirectionOfInput(input: DirectionalInput = DirectionalInput(this.input)): Float {
    return getMovementDirectionOfInput(this.yRot, input)
}

val LivingEntity.usingItemOrNull: ItemStack?
    get() = if (isUsingItem) useItem else null

fun LivingEntity.isInHand(itemStack: ItemStack?, hand: InteractionHand) =
    this.getItemInHand(hand) === itemStack

val LivingEntity.isBlockAction: Boolean
    get() = usingItemOrNull?.useAnimation === ItemUseAnimation.BLOCK

val LivingEntity.isBlockingServerside: Boolean
    get() {
        if (this.isBlocking) return true

        // 1.8 server + 1.9~1.21.4 protocol
        if (this.isUsingItem && !isBlocksAttacksExisting) {
            val usingItem = this.useItem

            // I don't know why but if you join 1.8 server with 1.21.11 client + 1.20.x protocol [useItem] will be same as [mainHandItem]
            if (isInHand(usingItem, InteractionHand.MAIN_HAND) && usingItem.isSword ||
                isInHand(usingItem, InteractionHand.OFF_HAND) && usingItem.item is ShieldItem
            ) {
                return true
            }
        }

        return false
    }

/**
 * @see LocalPlayer.isSlowDueToUsingItem
 */
val Player.isSlowDueToUsingItem: Boolean
    get() = isUsingItem && !(useItem[DataComponents.USE_EFFECTS] ?: UseEffects.DEFAULT).canSprint

fun Entity.lastRenderPos() = Vec3(this.xOld, this.yOld, this.zOld)

fun Player.wouldBeCloseToFallOff(position: Vec3, margin: Double = 0.05): Boolean {
    val hitbox =
        this.dimensions
            .makeBoundingBox(position)
            .inflate(-margin, 0.0, -margin)
            .move(0.0, this.fallDistance - this.maxUpStep(), 0.0)

    return this.level().noCollision(this, hitbox)
}

fun LocalPlayer.leavesBlock(input: DirectionalInput, margin: Double = 0.05, ticks: Int = 1): Boolean {
    val isSprinting = isSprinting || this.input.keyPresses.sprint
    val simulation = SimulatedPlayer.fromClientPlayer(input, jump = false, sprint = isSprinting)
    return (1..ticks).any {
        simulation.tick()
        simulation.hasBackedOffEdge || wouldBeCloseToFallOff(simulation.position(), margin)
    }
}

fun Player.canStandAt(position: Vec3, placed: BlockPos, margin: Double = 0.05): Boolean {
    if (!wouldBeCloseToFallOff(position, margin)) {
        return true
    }
    val feet = dimensions.makeBoundingBox(position)
        .inflate(-margin, 0.0, -margin)
        .move(0.0, -maxUpStep().toDouble(), 0.0)
    return feet.intersects(AABB(placed))
}

fun LocalPlayer.nextTickEyePosition(yaw: Float = yRot): Vec3 {
    val input = SimulatedInput.fromClientPlayer(DirectionalInput(this.input))
    val simulation = SimulatedPlayer.fromClientPlayer(input)
    simulation.yRot = yaw
    simulation.tick()
    return simulation.eyePosition
}

fun LocalPlayer.isCloseToEdge(
    directionalInput: DirectionalInput = DirectionalInput(this.input),
    distance: Double = 0.1,
    pos: Vec3 = this.position(),
): Boolean {
    val simulatedInput = SimulatedInput.fromClientPlayer(directionalInput, jump = false, sneaking = false)

    val simulatedPlayer = SimulatedPlayer.fromClientPlayer(
        simulatedInput
    )

    simulatedPlayer.setPos(pos)
    simulatedPlayer.tick()

    val nextVelocity = simulatedPlayer.deltaMovement
    val direction = if (nextVelocity.horizontalDistanceSqr() > 0.003 * 0.003) {
        nextVelocity.copy(y = 0.0).normalize()
    } else {
        val movementYaw = getMovementDirectionOfInput(directionalInput)
        Vec3.directionFromRotation(0.0F, movementYaw)
    }

    val from = pos.add(0.0, -0.1, 0.0)
    val to = from.fma(distance, direction)

    if (findEdgeCollision(from, to) != null) {
        return true
    }

    val playerPosInTwoTicks = simulatedPlayer.position().add(nextVelocity.copy(y = 0.0))

    return wouldBeCloseToFallOff(pos) || wouldBeCloseToFallOff(playerPosInTwoTicks)
}

/**
 * Check if the player can step up by [height] blocks, using the step check of [Entity.collide].
 */
fun LocalPlayer.canStep(height: Double = 1.0): Boolean {
    if (!horizontalCollision || isDescending || !onGround()) {
        // If we are not colliding with anything, we are not meant to step
        return false
    }

    val angle = Math.toRadians(this.yRot.toDouble())
    val movement = Vec3(-sin(angle) * 0.1, 0.0, cos(angle) * 0.1)

    fun horizontalProgress(step: Double) = Entity.collideBoundingBox(
        this, movement, this.boundingBox.move(0.0, step, 0.0), this.level(), []
    ).horizontalDistanceSqr()

    return horizontalProgress(height) > horizontalProgress(0.0)
}

fun LocalPlayer.isGroundWithin(height: Double): Boolean =
    !this.level().noBlockCollision(this, boundingBox.move(0.0, -height, 0.0))

/** Effect amplifier plus one, 0 without the effect. */
fun LivingEntity.effectLevel(effect: Holder<MobEffect>): Int = getEffect(effect)?.amplifier?.plus(1) ?: 0

fun getMovementDirectionOfInput(facingYaw: Float, input: DirectionalInput = DirectionalInput(player.input)): Float {
    var actualYaw = facingYaw
    val forwardMultiplier = when {
        input.backwards && !input.forwards -> {
            actualYaw += 180f
            -0.5f
        }

        input.forwards && !input.backwards -> 0.5f
        else -> 1f
    }

    if (input.left && !input.right) {
        actualYaw -= 90f * forwardMultiplier
    }
    if (input.right && !input.left) {
        actualYaw += 90f * forwardMultiplier
    }

    return actualYaw
}

@AddonApi
inline val Entity.horizontalSpeed: Double
    get() = deltaMovement.horizontalDistance()

@AddonApi
@JvmOverloads
fun Vec3.withStrafe(
    speed: Double = horizontalDistance(),
    strength: Double = 1.0,
    input: DirectionalInput? = DirectionalInput(player.input),
    yaw: Float = player.getMovementDirectionOfInput(input ?: DirectionalInput(player.input)),
): Vec3 {
    if (input?.isMoving == false) {
        return Vec3(0.0, y, 0.0)
    }

    val oneMinusStrength = 1.0 - strength
    val prevX = x * oneMinusStrength
    val prevZ = z * oneMinusStrength
    val usedSpeed = speed * strength

    val angle = Math.toRadians(yaw.toDouble())
    val newX = prevX - sin(angle) * usedSpeed
    val newZ = prevZ + cos(angle) * usedSpeed

    return Vec3(newX, y, newZ)
}

val Entity.lastPos: Vec3
    get() = Vec3(xo, yo, zo)

val Entity.throwMomentum: Vec3
    get() {
        //In Freeze, this momentum is the residual value before freezing.
        if (ModuleFreeze.running || isOlderThanOrEqual1_8) {
            return Vec3.ZERO
        }

        val isGliding = this is LivingEntity && isFallFlying
        val horizontal = if (isOlderThan1_21 && !isGliding) 0.0 else 1.0
        return position().subtract(lastPos).multiply(horizontal, if (onGround()) 0.0 else 1.0, horizontal)
    }

val Entity.rotation: Rotation
    get() = Rotation(this.yRot, this.xRot, true)

val LocalPlayer.lastRotation: Rotation
    get() = Rotation(this.yRotLast, this.xRotLast, true)

/**
 * Check if the entity is inside the world border.
 *
 * Mirrors the server-side attack/interact border check.
 *
 * @see net.minecraft.server.network.ServerGamePacketListenerImpl.handleAttack
 */
val Entity.isWithinWorldBorder: Boolean
    get() = level().worldBorder.isWithinBounds(blockPosition())

val Entity.box: AABB
    get() = boundingBox.inflate(pickRadius.toDouble())

private val cameraPos: Vec3 get() = mc.gameRenderer.mainCamera().position()

fun Position.cameraDistanceSq() = cameraPos.distanceToSqr(x(), y(), z())

fun Position.cameraDistance() = sqrt(cameraDistanceSq())

fun Vec3i.cameraDistanceSq() = cameraPos.distanceToSqr(x.toDouble(), y.toDouble(), z.toDouble())

/**
 * Allows to calculate the distance between the current entity and [entity] from the nearest corner of the bounding box
 */
fun Entity.boxedDistanceTo(entity: Entity): Double {
    return sqrt(squaredBoxedDistanceTo(entity))
}

fun Entity.squaredBoxedDistanceTo(entity: Entity): Double {
    return this.squaredBoxedDistanceTo(entity.eyePosition)
}

fun Entity.squaredBoxedDistanceTo(otherPos: Vec3): Double {
    return box.distanceToSqr(otherPos)
}

fun Entity.squareBoxedDistanceTo(entity: Entity, offsetPos: Vec3): Double {
    return box.move(offsetPos - position()).distanceToSqr(entity.eyePosition)
}

fun Entity.interpolateCurrentPosition(tickDelta: Float): Vec3 {
    if (this.tickCount == 0) {
        return this.position()
    }

    val tickDelta = tickDelta.toDouble()

    return Vec3(
        fma(tickDelta, this.x - this.xOld, this.xOld),
        fma(tickDelta, this.y - this.yOld, this.yOld),
        fma(tickDelta, this.z - this.zOld, this.zOld),
    )
}

fun Entity.interpolateCurrentRotation(tickDelta: Float): Rotation {
    if (this.tickCount == 0) {
        return this.rotation
    }

    return Rotation(
        fma(tickDelta, this.yRot - this.yRotO, this.yRotO),
        fma(tickDelta, this.xRot - this.xRotO, this.xRotO),
    )
}

/**
 * Mirrors the vanilla damage-reduction pipeline after the base amount is known.
 *
 * By default, this returns the remaining damage before absorption so callers can compare it
 * against `health + absorptionAmount`. Pass [includeAbsorption] to mirror the final health
 * loss applied by vanilla.
 *
 * @see net.minecraft.world.entity.player.Player#hurtServer
 * @see net.minecraft.world.entity.LivingEntity#hurtServer
 * @see net.minecraft.world.entity.LivingEntity#getDamageAfterArmorAbsorb
 * @see net.minecraft.world.entity.LivingEntity#getDamageAfterMagicAbsorb
 * @see net.minecraft.world.entity.LivingEntity#actuallyHurt
 */
@Suppress("detekt:all")
@JvmOverloads
fun LivingEntity.getEffectiveDamage(
    source: DamageSource,
    damage: Float,
    ignoreShield: Boolean = false,
    includeAbsorption: Boolean = false
): Float {
    val level = this.level()
    val serverLevel = level as? ServerLevel

    if ((serverLevel != null && this.isInvulnerableTo(serverLevel, source)) ||
        (serverLevel == null && this.isInvulnerableToBase(source))
    ) {
        return 0.0F
    }

    if (this.isDeadOrDying) {
        return 0.0F
    }

    var amount = damage

    if (this is Player) {
        if (this.abilities.invulnerable && !source.`is`(DamageTypeTags.BYPASSES_INVULNERABILITY))
            return 0.0F

        if (source.scalesWithDifficulty()) {
            when (level.difficulty) {
                Difficulty.PEACEFUL -> {
                    amount = 0.0f
                }

                Difficulty.EASY -> {
                    amount = (amount / 2.0f + 1.0f).coerceAtMost(amount)
                }

                Difficulty.HARD -> {
                    amount = amount * 3.0f / 2.0f
                }

                else -> {}
            }
        }
    }

    if (amount == 0.0F)
        return 0.0F

    if (source.`is`(DamageTypeTags.IS_FIRE) && this.hasEffect(MobEffects.FIRE_RESISTANCE))
        return 0.0F

    if (!ignoreShield) {
        amount -= getBlockedDamage(source, amount)
        if (amount == 0.0F) {
            return 0.0F
        }
    }

    // Do we need to take the timeUntilRegen mechanic into account?

    amount = this.getDamageAfterArmorAbsorb(source, amount)
    amount = this.getDamageAfterMagicAbsorb(source, amount)

    if (includeAbsorption) {
        amount = (amount - this.absorptionAmount).coerceAtLeast(0.0F)
    }

    return amount
}

/**
 * Mirrors the vanilla blast-power setup of explosive entities.
 *
 * TNT minecarts use the current speed to reproduce vanilla's upper-bound radius because
 * `net.minecraft.world.entity.vehicle.minecart.MinecartTNT#explode` multiplies the speed
 * term by server-side randomness.
 *
 * @see net.minecraft.world.entity.boss.enderdragon.EndCrystal.hurtServer
 * @see net.minecraft.world.entity.item.PrimedTnt
 * @see net.minecraft.world.entity.vehicle.minecart.MinecartTNT.explode
 * @see net.minecraft.world.entity.monster.Creeper
 */
fun LivingEntity.getExplosionDamageFromEntity(entity: Entity): Float {
    return when (entity) {
        is EndCrystal -> getDamageFromExplosion(
            pos = entity.position(),
            power = 6f,
            explosionRange = 12f,
            damageDistance = 144f,
            damageSource = Explosion.getDefaultDamageSource(this.level(), entity)
        )

        is PrimedTnt -> getDamageFromExplosion(
            pos = entity.position().add(0.0, 0.0625, 0.0),
            power = 4f,
            explosionRange = 8f,
            damageDistance = 64f,
            damageSource = Explosion.getDefaultDamageSource(this.level(), entity)
        )

        is MinecartTNT -> getDamageFromExplosion(
            pos = entity.position(),
            power = entity.getMaximumPotentialExplosionPower(),
            damageSource = Explosion.getDefaultDamageSource(this.level(), entity)
        )

        is Creeper -> {
            val f = if (entity.isPowered) 2f else 1f
            getDamageFromExplosion(
                pos = entity.position(),
                power = entity.explosionRadius * f,
                damageSource = Explosion.getDefaultDamageSource(this.level(), entity)
            )
        }

        else -> 0f
    }
}

/**
 * Mirrors the vanilla entity damage formula for explosions.
 *
 * Pass [damageSource] when the original explosion type is known so shield checks and
 * source-sensitive tags stay aligned with vanilla.
 *
 * @see net.minecraft.world.level.ExplosionDamageCalculator#getEntityDamageAmount
 * @see net.minecraft.world.level.ServerExplosion#getSeenPercent
 */
@Suppress("LongParameterList")
fun LivingEntity.getDamageFromExplosion(
    pos: Vec3,
    power: Float = 6f,
    explosionRange: Float = power * 2f, // allows setting precomputed values
    damageDistance: Float = explosionRange * explosionRange,
    exclude: Collection<BlockPos>? = null,
    include: BlockPos? = null,
    maxBlastResistance: Float? = null,
    entityBoundingBox: AABB? = null,
    damageSource: DamageSource? = null,
): Float {
    val distSqr = this.distanceToSqr(pos)
    if (distSqr > damageDistance) {
        return 0f
    }

    return withoutShapeChanges {
        val useTweakedMethod = exclude != null ||
            maxBlastResistance != null ||
            include != null ||
            entityBoundingBox != null

        val exposure = if (useTweakedMethod) {
            getExposureToExplosion(pos, exclude, include, maxBlastResistance, entityBoundingBox)
        } else {
            ServerExplosion.getSeenPercent(pos, this)
        }

        val distanceDecay = 1.0 - (sqrt(distSqr) / explosionRange.toDouble())
        val pre1 = exposure.toDouble() * distanceDecay

        val preprocessedDamage = (pre1 * pre1 + pre1) / 2.0 * 7.0 * explosionRange.toDouble() + 1.0

        val actualDamageSource = damageSource
            ?: DamageSource(this.level().damageSources().explosion(null).typeHolder(), pos)
        getEffectiveDamage(actualDamageSource, preprocessedDamage.toFloat())
    }
}

/**
 * Basically [ServerExplosion.getSeenPercent] but this method allows us to exclude blocks using [exclude].
 *
 * @see net.minecraft.world.level.ServerExplosion.getSeenPercent
 */
@Suppress("NestedBlockDepth")
private fun LivingEntity.getExposureToExplosion(
    source: Vec3,
    exclude: Collection<BlockPos>?,
    include: BlockPos?,
    maxBlastResistance: Float?,
    entityBoundingBox: AABB?
): Float {
    val entityBoundingBox1 = entityBoundingBox ?: boundingBox
    val shapeContext = EntityCollisionContext(
        isDescending,
        false,
        entityBoundingBox1.minY,
        mainHandItem,
        false,
        this
    )

    val stepX = 1.0 / fma(entityBoundingBox1.xsize, 2.0, 1.0)
    val stepY = 1.0 / fma(entityBoundingBox1.ysize, 2.0, 1.0)
    val stepZ = 1.0 / fma(entityBoundingBox1.zsize, 2.0, 1.0)

    val offsetX = (1.0 - floor(1.0 / stepX) * stepX) / 2.0
    val offsetZ = (1.0 - floor(1.0 / stepZ) * stepZ) / 2.0

    if (stepX < 0.0 || stepY < 0.0 || stepZ < 0.0) {
        return 0f
    }

    var hits = 0
    var totalRays = 0

    var currentXStep = 0.0
    while (currentXStep <= 1.0) {
        var currentYStep = 0.0
        while (currentYStep <= 1.0) {
            var currentZStep = 0.0
            while (currentZStep <= 1.0) {
                val sampleX = Mth.lerp(currentXStep, entityBoundingBox1.minX, entityBoundingBox1.maxX)
                val sampleY = Mth.lerp(currentYStep, entityBoundingBox1.minY, entityBoundingBox1.maxY)
                val sampleZ = Mth.lerp(currentZStep, entityBoundingBox1.minZ, entityBoundingBox1.maxZ)

                val samplePoint = Vec3(sampleX + offsetX, sampleY, sampleZ + offsetZ)
                val hitResult = this.level().raycast(
                    ClipContext(
                        samplePoint,
                        source,
                        ClipContext.Block.COLLIDER,
                        ClipContext.Fluid.NONE,
                        shapeContext
                    ),
                    exclude,
                    include,
                    maxBlastResistance
                )

                if (hitResult.type == HitResult.Type.MISS) {
                    hits++
                }

                totalRays++
                currentZStep += stepZ
            }
            currentYStep += stepY
        }
        currentXStep += stepX
    }

    return hits.toFloat() / totalRays.toFloat()
}

/**
 * Uses the current horizontal speed to reproduce the vanilla TNT minecart blast upper bound.
 *
 * @see net.minecraft.world.entity.vehicle.minecart.MinecartTNT.explode
 */
private fun MinecartTNT.getMaximumPotentialExplosionPower(): Float {
    val currentHorizontalSpeed = sqrt(this.deltaMovement.horizontalDistanceSqr()).coerceAtMost(5.0).toFloat()
    return 4f + currentHorizontalSpeed * 1.5f
}

/**
 * Sometimes the server does not publish the actual entity health with its metadata.
 * This function incorporates other sources to get the actual value.
 *
 * Currently, uses the following sources:
 * 1. Scoreboard
 */
fun LivingEntity.getActualHealth(fromScoreboard: Boolean = true): Float {
    if (fromScoreboard) {
        val health = getHealthFromScoreboard()

        if (health != null) {
            return health
        }
    }


    return health
}

private val HEALTH_KEYWORDS = arrayOf("❤", "HP", "Health", "Здоровья", "Здоровье")

fun LivingEntity.hasHealthScoreboard(): Boolean {
    if (this == player) return false

    val objective = this.level().scoreboard.getDisplayObjective(DisplaySlot.BELOW_NAME) ?: return false
    val displayName = objective.displayName.string

    return HEALTH_KEYWORDS.any { displayName.contains(it) }
}

private fun LivingEntity.getHealthFromScoreboard(): Float? {
    if (!this.hasHealthScoreboard()) return null
    val objective = this.level().scoreboard.getDisplayObjective(DisplaySlot.BELOW_NAME)
    val score = objective?.scoreboard?.getPlayerScoreInfo(this, objective) ?: return null

    return score.value().toFloat()
}

fun Entity.getBoundingBoxAt(pos: Vec3): AABB {
    return boundingBox.move(pos - this.position())
}

fun Entity.getEyePositionAt(feet: Vec3): Vec3 = feet.add(0.0, eyeHeight.toDouble(), 0.0)

/**
 * Where the server last placed this entity. [Entity.position] only catches up while the entity ticks, so it falls
 * behind while ticks are held back.
 */
val Entity.serverPosition: Vec3
    get() = positionCodec.base

fun Entity.serverBox(): AABB = getBoundingBoxAt(serverPosition)

/**
 * Check if the entity collides with anything below his bounding box.
 */
fun Entity.doesNotCollideBelow(until: Double = -64.0): Boolean {
    if (this.y < until || boundingBox.minY < until) {
        return true
    }

    val offsetBb = boundingBox.setMinY(until)
    return this.level().noBlockCollision(this, offsetBb)
}

/**
 * Check if the entity box collides with any block in the world at the given [pos].
 */
fun Entity.doesCollideAt(pos: Vec3 = this.position()): Boolean {
    return !this.level().noBlockCollision(this, getBoundingBoxAt(pos))
}

/**
 * Check if the entity is likely falling to the void based on the given position and bounding box.
 */
fun Entity.wouldFallIntoVoid(pos: Vec3, voidLevel: Double = -64.0, safetyExpand: Double = 0.0): Boolean {
    val offsetBb = getBoundingBoxAt(pos)

    if (pos.y < voidLevel || offsetBb.minY < voidLevel) {
        return true
    }

    // If there is no collision to void threshold, we don't want to teleport down.
    val boundingBox = offsetBb
        // Set the minimum Y to the void threshold to check for collisions below the player
        .setMinY(voidLevel)
        // Expand the bounding box to check if there might be blocks to safely land on
        .inflate(safetyExpand, 0.0, safetyExpand)
    return this.level().noBlockCollision(this, boundingBox)
}


fun LocalPlayer.warp(pos: Vec3? = null, onGround: Boolean = false) {
    val vehicle = this.vehicle

    if (vehicle != null) {
        pos?.let(vehicle::setPos)
        connection.send(ServerboundMoveVehiclePacket.fromEntity(vehicle))
        return
    }

    if (pos != null) {
        connection.send(ServerboundMovePlayerPacket.Pos(pos.x, pos.y, pos.z, onGround, horizontalCollision))
    } else {
        connection.send(ServerboundMovePlayerPacket.StatusOnly(onGround, horizontalCollision))
    }
}

fun LocalPlayer.isInHole(feetBlockPos: BlockPos = getFeetBlockPos()): Boolean {
    return DIRECTIONS_EXCLUDING_UP.all {
        feetBlockPos.relative(it).isBlastResistant()
    }
}

fun LocalPlayer.isBurrowed(): Boolean {
    return getFeetBlockPos().isBlastResistant()
}

fun LocalPlayer.getFeetBlockPos(): BlockPos {
    val bb = boundingBox
    return BlockPos(
        Mth.floor(Mth.lerp(0.5, bb.minX, bb.maxX)),
        Mth.ceil(bb.minY),
        Mth.floor(Mth.lerp(0.5, bb.minZ, bb.maxZ))
    )
}

val LivingEntity.wouldBlockHit
    get() = !isOlderThanOrEqual1_8 &&
        this.blockedByShield(this.level().damageSources().playerAttack(player))

/**
 * @see <a href="https://minecraft.fandom.com/wiki/Magma_Block#Damage">Magma Block — Damage</a>
 */
val LocalPlayer.immuneToMagmaBlocks
    get() = this.hasEffect(MobEffects.FIRE_RESISTANCE)
        || (this.getEffect(MobEffects.RESISTANCE)?.amplifier ?: -1) >= 4
        || this.isCreative
        || this.isSpectator
        || this.getItemBySlot(EquipmentSlot.FEET).getEnchantment(Enchantments.FROST_WALKER) > 0

/**
 * @receiver the specific bounding box of a player, mob or even another block.
 */
fun AABB.isOnMagmaBlock(): Boolean {
    // Blocks that are the height of a trapdoor or lower
    // (such as snow layers, carpets, repeaters, or comparators)
    // do not prevent a magma block from damaging mobs and players above it.
    // Therefore, we expand the box downward by 0.2 blocks.
    val expandedBox = inflate(0.0, 0.1, 0.0)
        .move(0.0, -0.1, 0.0)

    // Scan the blocks in the bottom layer of the expanded box with the vanilla block scan API,
    // keeping the per-block collision shape check from the original implementation.
    return world.findBlocksIn(expandedBox.setMaxY(expandedBox.minY))
        .filterState { it.block is MagmaBlock }
        .anyMatched { pos, state ->
            val shape = state.getCollisionShape(world, pos)
            shape intersects expandedBox
        }
}

val Entity?.cameraDistance: Float
    get() {
        var scale: Float
        var distance: Float
        if (this is LivingEntity) {
            scale = this.scale
            distance = this.getAttributeValue(Attributes.CAMERA_DISTANCE).toFloat()
        } else {
            scale = 1f
            distance = 4f
        }

        (this?.vehicle as? LivingEntity)
            ?.takeIf { this.isPassenger }
            ?.also { mount ->
                scale = max(scale, mount.scale)
                distance = max(distance, mount.getAttributeValue(Attributes.CAMERA_DISTANCE).toFloat())
            }

        return scale * distance
    }
