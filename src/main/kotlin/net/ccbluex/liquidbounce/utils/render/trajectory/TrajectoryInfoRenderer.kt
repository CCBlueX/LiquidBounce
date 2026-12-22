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

package net.ccbluex.liquidbounce.utils.render.trajectory

import net.ccbluex.liquidbounce.features.module.modules.movement.ModuleFreeze
import net.ccbluex.liquidbounce.render.WorldRenderEnvironment
import net.ccbluex.liquidbounce.render.drawBox
import net.ccbluex.liquidbounce.render.drawBoxSide
import net.ccbluex.liquidbounce.render.drawCircleOutline
import net.ccbluex.liquidbounce.render.drawGradientCircle
import net.ccbluex.liquidbounce.render.drawLines
import net.ccbluex.liquidbounce.render.drawLinesWithWidth
import net.ccbluex.liquidbounce.render.engine.type.Color4b
import net.ccbluex.liquidbounce.render.utils.MutableVertexList
import net.ccbluex.liquidbounce.render.utils.lineStripAsLines
import net.ccbluex.liquidbounce.render.withPositionRelativeToCamera
import net.ccbluex.liquidbounce.render.withPush
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.block.stateOrEmpty
import net.ccbluex.liquidbounce.utils.client.mc
import net.ccbluex.liquidbounce.utils.client.player
import net.ccbluex.liquidbounce.utils.math.toRadians
import net.ccbluex.liquidbounce.utils.client.world
import net.ccbluex.liquidbounce.utils.entity.box
import net.ccbluex.liquidbounce.utils.math.copy
import net.ccbluex.liquidbounce.utils.math.minus
import net.ccbluex.liquidbounce.utils.math.move
import net.ccbluex.liquidbounce.utils.math.scaleMut
import net.ccbluex.liquidbounce.utils.math.set
import net.ccbluex.liquidbounce.utils.math.withLength
import net.minecraft.core.BlockPos
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.projectile.Projectile
import net.minecraft.world.entity.projectile.ProjectileUtil
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.ClipContext
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.EntityHitResult
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import net.minecraft.world.phys.shapes.CollisionContext
import kotlin.jvm.optionals.getOrNull
import kotlin.math.cos
import kotlin.math.sin

class TrajectoryInfoRenderer @Suppress("LongParameterList") constructor(
    /**
     * Entity used by the simulation as the projectile source.
     *
     * This affects spawn position, inherited momentum, clip context, collision filtering,
     * and projectile-specific hit margin handling.
     */
    val simulationOwner: Entity,
    /**
     * Entity displayed as the projectile owner in UI.
     *
     * This is separate from [simulationOwner] because some real projectiles have no traceable owner and
     * still need a non-null simulation source entity.
     */
    val displayOwner: Entity?,
    val icon: ItemStack,
    velocity: Vec3,
    pos: Vec3,
    val trajectoryInfo: TrajectoryInfo,
    val trajectoryType: TrajectoryType,
    val areaEffect: TrajectoryAreaEffect?,
    /**
     * Only used for rendering. No effect on simulation.
     */
    val type: Type,
    /**
     * The visualization should be what-you-see-is-what-you-get, so we use the actual current position of the player
     * for simulation. Since the trajectory line should follow the player smoothly, we offset it by some amount.
     */
    private val renderOffset: Vec3
) {
    enum class Type {
        /**
         * From the entity holding items.
         *
         * @see [getHypotheticalTrajectory]
         */
        HYPOTHETICAL,

        /**
         * From a moving entity, such as [net.minecraft.world.entity.projectile.Projectile].
         */
        REAL,
    }

    companion {
        @JvmOverloads
        fun getHypotheticalTrajectory(
            simulationOwner: Entity,
            trajectoryInfo: TrajectoryInfo,
            trajectoryType: TrajectoryType,
            rotation: Rotation,
            areaEffect: TrajectoryAreaEffect? = null,
            icon: ItemStack = ItemStack.EMPTY,
            partialTicks: Float = mc.deltaTracker.getGameTimeDeltaPartialTick(true),
        ): TrajectoryInfoRenderer {
            val yawRadians = rotation.yaw.toRadians()
            val pitchRadians = rotation.pitch.toRadians()

            val interpolatedOffset =
                simulationOwner.getPosition(partialTicks) - simulationOwner.position()

            val pos = Vec3(
                simulationOwner.x,
                simulationOwner.eyeY - 0.10000000149011612,
                simulationOwner.z
            )

            var velocity = projectileDirectionFromRotation(
                yawRadians = yawRadians,
                pitchRadians = pitchRadians,
                pitchWithRollRadians = (rotation.pitch + trajectoryInfo.roll).toRadians()
            ).withLength(trajectoryInfo.initialVelocity)

            //In Freeze, this momentum is the residual value before freezing.
            if (trajectoryInfo.copiesPlayerVelocity && !ModuleFreeze.running) {
                velocity = velocity.add(
                    simulationOwner.deltaMovement.x,
                    if (simulationOwner.onGround()) 0.0 else simulationOwner.deltaMovement.y,
                    simulationOwner.deltaMovement.z
                )
            }

            return TrajectoryInfoRenderer(
                simulationOwner = simulationOwner,
                displayOwner = simulationOwner,
                icon = icon,
                velocity = velocity,
                pos = pos,
                trajectoryInfo = trajectoryInfo,
                trajectoryType = trajectoryType,
                areaEffect = areaEffect,
                type = Type.HYPOTHETICAL,
                renderOffset = interpolatedOffset.add(-cos(yawRadians) * 0.16, 0.0, -sin(yawRadians) * 0.16)
            )
        }

        /**
         * @see Projectile.shootFromRotation
         */
        private fun projectileDirectionFromRotation(
            yawRadians: Float,
            pitchRadians: Float,
            pitchWithRollRadians: Float,
        ): Vec3 = Vec3(
            -sin(yawRadians) * cos(pitchRadians).toDouble(),
            -sin(pitchWithRollRadians).toDouble(),
            cos(yawRadians) * cos(pitchRadians).toDouble()
        )
    }

    private val velocity = velocity.copy() // Used as mutable
    private val pos = pos.copy() // Used as mutable

    private val hitbox = trajectoryInfo.hitbox()
    private val mutableBlockPos = BlockPos.MutableBlockPos()

    fun displayPosition(pos: Vec3): Vec3 = pos.add(renderOffset)

    fun runSimulation(
        maxTicks: Int,
    ): SimulationResult {
        fun tickVelocity() {
            val blockState = world.getBlockState(mutableBlockPos.set(pos.x, pos.y, pos.z))
            // Check is next position water
            val drag = if (!blockState.fluidState.isEmpty) {
                trajectoryInfo.dragInWater
            } else {
                trajectoryInfo.drag
            }

            velocity.scaleMut(drag).move(y = -trajectoryInfo.gravity)
        }

        val positions = mutableListOf<Vec3>()
        val requiresInitialTickCorrection = this.trajectoryType.requiresInitialTickCorrection

        // Apply first-tick physics to velocity only, mimicking server spawn reset
        if (requiresInitialTickCorrection) {
            tickVelocity()
        }

        // Now start normal simulation, starting from currTicks = 1
        val prevPos = pos.copy()
        var currTicks = if (requiresInitialTickCorrection) 1 else 0

        while (currTicks < maxTicks) {
            if (pos.y < world.minY) {
                break
            }

            val hitResult = checkForHits(prevPos.set(pos), pos.move(velocity))

            if (hitResult != null) {
                hitResult.second?.let {
                    positions += it
                }

                return SimulationResult(hitResult.first, positions)
            }

            tickVelocity()

            // Draw path
            positions += pos.copy()

            currTicks++
        }

        if (positions.isEmpty()) {
            positions += pos
        }

        return SimulationResult(null, positions)
    }

    private fun checkForHits(
        posBefore: Vec3,
        posAfter: Vec3
    ): Pair<HitResult, Vec3?>? {
        val blockHitResult = world.clip(
            ClipContext(
                posBefore,
                posAfter,
                ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE,
                simulationOwner
            )
        )
        if (blockHitResult.type != HitResult.Type.MISS) {
            return blockHitResult to blockHitResult.location
        }

        val entityHitResult = ProjectileUtil.getEntityHitResult(
            world,
            simulationOwner,
            posBefore,
            posAfter,
            hitbox.move(posBefore).expandTowards(posAfter - posBefore).inflate(1.0),
            {
                val canCollide = !it.isSpectator && it.isAlive
                val shouldCollide = it.isPickable || simulationOwner !== player && it === player

                return@getEntityHitResult canCollide && shouldCollide &&
                    !simulationOwner.isPassengerOfSameVehicle(it)
            },
            if (simulationOwner is Projectile) ProjectileUtil.computeMargin(simulationOwner) else 0f,
        )

        return if (entityHitResult != null && entityHitResult.type != HitResult.Type.MISS) {
            val hitPos = entityHitResult.entity.box.inflate(trajectoryInfo.hitboxRadius).clip(posBefore, posAfter)

            entityHitResult to hitPos.getOrNull()
        } else {
            null
        }
    }

    context(env: WorldRenderEnvironment)
    fun drawTrajectoryForProjectile(
        maxTicks: Int,
        partialTicks: Float,
        trajectoryColor: Color4b,
        blockHitColor: Color4b?,
        entityHitColor: Color4b?,
        lineWidth: Float = 1f,
    ): SimulationResult {
        val simulationResult = runSimulation(maxTicks)

        val (landingPosition, positions) = simulationResult

        env.drawTrajectoryForProjectile(positions, trajectoryColor.argb, lineWidth)

        when (landingPosition) {
            null -> return simulationResult
            is BlockHitResult -> if (blockHitColor != null) {
                env.renderHitBlockFace(landingPosition, blockHitColor)
            }
            is EntityHitResult -> if (entityHitColor != null) {
                landingPosition.entity.takeIf { it !== mc.cameraEntity }?.let {
                    env.drawHitEntities(entityHitColor, [it], partialTicks)
                }
            }
            else -> error("Unexpected HitResult type: ${landingPosition.javaClass.name}")
        }

        if (areaEffect != null) {
            env.drawTrajectoryAreaEffect(
                landingPosition.location,
                areaEffect,
                trajectoryColor = trajectoryColor,
                entityHitColor = entityHitColor,
                partialTicks = partialTicks,
            )
        }

        return simulationResult
    }

    private fun WorldRenderEnvironment.drawTrajectoryForProjectile(
        positions: List<Vec3>,
        argb: Int,
        lineWidth: Float,
    ) {
        val origin = positions.firstOrNull() ?: return
        val lineVertices = MutableVertexList(positions.size).addAllRelative(positions, origin)
            .lineStripAsLines()

        // Don't use LineStrip because in batch mode
        poseStack.pushPose()
        poseStack.translate(displayPosition(origin).subtract(camera.position()))
        if (lineWidth == 1f) {
            drawLines(argb, lineVertices)
        } else {
            drawLinesWithWidth(argb, lineWidth, lineVertices)
        }
        poseStack.popPose()
    }

    @JvmRecord
    data class SimulationResult(
        val hitResult: HitResult?,
        val positions: List<Vec3>,
    )
}

private fun WorldRenderEnvironment.drawTrajectoryAreaEffect(
    landingPosition: Vec3,
    effect: TrajectoryAreaEffect,
    trajectoryColor: Color4b,
    entityHitColor: Color4b?,
    partialTicks: Float,
) {
    withPositionRelativeToCamera(landingPosition) {
        if (!effect.isKnockbackOnly) {
            drawGradientCircle(
                outerRadius = effect.radius,
                innerRadius = 0f,
                outerColor = trajectoryColor.alpha(60),
                innerColor = Color4b.TRANSPARENT,
                noDepthTest = false,
            )
        }
        poseStack.withPush {
            translate(0.0, 0.001, 0.0)
            drawCircleOutline(effect.radius, trajectoryColor, noDepthTest = false)
        }
    }

    if (entityHitColor == null || effect.targetFilter == TrajectoryAreaEffect.TargetFilter.NONE) {
        return
    }

    val radius = effect.radius.toDouble()
    val box = AABB(landingPosition, landingPosition).inflate(radius)
    val rangeSq = radius * radius
    val targets = world.getEntitiesOfClass(LivingEntity::class.java, box) { entity ->
        entity.distanceToSqr(landingPosition) <= rangeSq && entity !== player &&
            (effect.targetFilter != TrajectoryAreaEffect.TargetFilter.POTION_AFFECTED || entity.isAffectedByPotions)
    }

    drawHitEntities(entityHitColor, targets, partialTicks)
}

private fun WorldRenderEnvironment.drawHitEntities(
    entityHitColor: Color4b,
    entities: List<Entity>,
    partialTicks: Float
) {
    for (entity in entities) {
        val pos = entity.getPosition(partialTicks)

        withPositionRelativeToCamera(pos) {
            drawBox(
                entity
                    .getDimensions(entity.pose)
                    .makeBoundingBox(Vec3.ZERO),
                entityHitColor,
            )
        }
    }
}

private fun WorldRenderEnvironment.renderHitBlockFace(blockHitResult: BlockHitResult, color: Color4b) {
    val currPos = blockHitResult.blockPos
    val currState = currPos.stateOrEmpty

    val bestBox = currState.getShape(world, currPos, CollisionContext.of(player)).toAabbs()
        .filter { blockHitResult.location in it.inflate(0.01).move(currPos) }
        .minByOrNull { it.distanceToSqr(blockHitResult.location) }

    if (bestBox != null) {
        withPositionRelativeToCamera(currPos) {
            drawBoxSide(
                bestBox,
                side = blockHitResult.direction,
                faceColor = color,
            )
        }
    }
}
