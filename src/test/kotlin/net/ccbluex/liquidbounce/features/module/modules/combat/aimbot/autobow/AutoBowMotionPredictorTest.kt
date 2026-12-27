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

package net.ccbluex.liquidbounce.features.module.modules.combat.aimbot.autobow

import net.ccbluex.liquidbounce.test.MinecraftBootstrap
import net.ccbluex.liquidbounce.utils.render.trajectory.TrajectoryInfo
import net.minecraft.core.BlockPos
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.CollisionGetter
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.border.WorldBorder
import net.minecraft.world.level.material.FluidState
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.minecraft.world.phys.shapes.VoxelShape
import org.junit.jupiter.api.BeforeAll
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class AutoBowMotionPredictorTest {

    private class TestCollisionLevel(
        private val blocks: Map<BlockPos, BlockState>,
    ) : CollisionGetter {
        private val border = WorldBorder()

        override fun getWorldBorder(): WorldBorder = border

        override fun getChunkForCollisions(chunkX: Int, chunkZ: Int): BlockGetter = this

        override fun getEntityCollisions(entity: Entity?, area: AABB): List<VoxelShape> = emptyList()

        override fun getBlockEntity(pos: BlockPos): BlockEntity? = null

        override fun getBlockState(pos: BlockPos): BlockState = blocks[pos] ?: Blocks.AIR.defaultBlockState()

        override fun getFluidState(pos: BlockPos): FluidState = getBlockState(pos).fluidState

        override fun getHeight(): Int = 256

        override fun getMinY(): Int = -64
    }

    private fun flatFloor(
        minX: Int = -20,
        maxX: Int = 20,
        minZ: Int = -20,
        maxZ: Int = 20,
    ): MutableMap<BlockPos, BlockState> {
        val map = HashMap<BlockPos, BlockState>()
        val stone = Blocks.STONE.defaultBlockState()
        for (x in minX..maxX) {
            for (z in minZ..maxZ) {
                map[BlockPos(x, -1, z)] = stone
            }
        }
        return map
    }

    private class KinematicsSpec {
        var pos: Vec3 = Vec3(0.5, 0.0, 0.5)
        var vx: Double = 0.0
        var vy: Double = 0.0
        var vz: Double = 0.0
        var yRot: Float = 0.0f
        var xRot: Float = 0.0f
        var omega: Double = 0.0
        var dyaw4Abs: Double = 0.0
        var flags: Int = AutoBowMotionSample.FLAG_ON_GROUND
        var straightness: Double = 1.0
        var jumpCount: Int = 0
        var reversalCount: Int = 0
        var confRadius40: Double = 10.0
        var meanX24: Double? = null
        var meanZ24: Double? = null
        var nearestOther: AutoBowNearestOther? = null
        var airFraction40: Double = 0.0
    }

    private fun kinematics(configure: KinematicsSpec.() -> Unit = {}): AutoBowMotionKinematics {
        val spec = KinematicsSpec().apply(configure)
        val sample = AutoBowMotionSample(
            tick = 40,
            pos = spec.pos,
            yRot = spec.yRot,
            xRot = spec.xRot,
            flags = spec.flags,
            hurtTime = 0,
        )
        val stats = AutoBowMotionStats(
            effectiveAge = 0.0,
            accelRatio = 1.0,
            straightness = spec.straightness,
            persistence12Num = 0.0,
            persistence12Den = 0.0,
            jumpCount = spec.jumpCount,
            reversalCount = spec.reversalCount,
        )
        val context = AutoBowMotionContext(
            avg10Vel = Vec3(spec.vx, 0.0, spec.vz),
            meanCenter24 = Vec3(spec.meanX24 ?: spec.pos.x, 0.0, spec.meanZ24 ?: spec.pos.z),
            nearestOther = spec.nearestOther,
            confRadius40 = spec.confRadius40,
            airFraction40 = spec.airFraction40,
            historyLength = 40,
            contextFlags = 0,
        )
        return AutoBowMotionKinematics(
            pos = spec.pos,
            vel = Vec3(spec.vx, spec.vy, spec.vz),
            cur = sample,
            omega = spec.omega,
            dyaw4Abs = spec.dyaw4Abs,
            stats = stats,
            context = context,
        )
    }

    @Test
    fun `predicts stationary target at current position`() {
        val level = TestCollisionLevel(flatFloor())
        val start = Vec3(3.5, 0.0, 4.5)
        val path = AutoBowMotionPredictor.predict(level, null, kinematics { pos = start }, Vec3(3.5, 1.62, -12.0))
        val future = path.positionAt(15.0)
        assertTrue(future.distanceTo(start) < 1.0E-6)
        assertTrue(path.hitProbabilityAt(15.0) > 0.85)
    }

    @Test
    fun `predicts straight sprint runner along heading`() {
        val level = TestCollisionLevel(flatFloor())
        val kin = kinematics {
            pos = Vec3(0.5, 0.0, 0.5)
            vx = 0.28
            yRot = -90.0f
            flags = AutoBowMotionSample.FLAG_ON_GROUND or AutoBowMotionSample.FLAG_SPRINTING
        }
        val path = AutoBowMotionPredictor.predict(level, null, kin, Vec3(0.5, 1.62, -20.0))
        val future = path.positionAt(10.0)
        assertTrue(future.x > 2.6 && future.x < 3.7)
        assertTrue(abs(future.z - 0.5) < 0.2)
        assertTrue(future.y in -0.05..0.45)
    }

    @Test
    fun `predicts jump apex and landing on flat ground`() {
        val level = TestCollisionLevel(flatFloor())
        val kin = kinematics {
            pos = Vec3(0.5, 0.42, 0.5)
            vx = 0.26
            vy = (LivingEntity.BASE_JUMP_POWER.toDouble() - LivingEntity.DEFAULT_BASE_GRAVITY) * 0.98
            yRot = -90.0f
            flags = AutoBowMotionSample.FLAG_SPRINTING
        }
        val path = AutoBowMotionPredictor.predict(level, null, kin, Vec3(0.5, 1.62, -18.0))
        val apex = path.positionAt(5.0)
        val landed = path.positionAt(12.0)
        assertTrue(apex.y > 0.95)
        assertTrue(abs(landed.y) < 0.35)
    }

    @Test
    fun `slides along solid wall instead of phasing through`() {
        val blocks = flatFloor()
        val stone = Blocks.STONE.defaultBlockState()
        for (z in -10..10) {
            blocks[BlockPos(2, 0, z)] = stone
            blocks[BlockPos(2, 1, z)] = stone
        }
        val level = TestCollisionLevel(blocks)
        val kin = kinematics {
            pos = Vec3(0.5, 0.0, 0.5)
            vx = 0.20
            vz = 0.20
            yRot = -45.0f
            flags = AutoBowMotionSample.FLAG_ON_GROUND or AutoBowMotionSample.FLAG_SPRINTING
        }
        val path = AutoBowMotionPredictor.predict(level, null, kin, Vec3(-12.0, 1.62, 0.5))
        val future = path.positionAt(14.0)
        assertTrue(future.x < 1.85)
        assertTrue(future.z > 2.0)
    }

    @Test
    fun `steps up slab smoothly`() {
        val blocks = flatFloor()
        val slab = Blocks.SMOOTH_STONE_SLAB.defaultBlockState()
        for (x in 2..12) {
            for (z in -5..5) {
                blocks[BlockPos(x, 0, z)] = slab
            }
        }
        val level = TestCollisionLevel(blocks)
        val kin = kinematics {
            pos = Vec3(0.5, 0.0, 0.5)
            vx = 0.25
            yRot = -90.0f
            flags = AutoBowMotionSample.FLAG_ON_GROUND or AutoBowMotionSample.FLAG_SPRINTING
        }
        val path = AutoBowMotionPredictor.predict(level, null, kin, Vec3(0.5, 1.62, -18.0))
        val future = path.positionAt(10.0)
        assertTrue(future.x > 1.8)
        assertTrue(future.y in 0.45..0.78)
    }

    @Test
    fun `turns along narrow bridge instead of walking into void`() {
        val blocks = HashMap<BlockPos, BlockState>()
        val bridge = Blocks.STONE.defaultBlockState()
        for (x in 0..3) {
            blocks[BlockPos(x, -1, 0)] = bridge
        }
        for (z in 0..10) {
            blocks[BlockPos(3, -1, z)] = bridge
        }
        val level = TestCollisionLevel(blocks)
        val kin = kinematics {
            pos = Vec3(1.5, 0.0, 0.5)
            vx = 0.26
            yRot = -45.0f
            flags = AutoBowMotionSample.FLAG_ON_GROUND or AutoBowMotionSample.FLAG_SPRINTING
        }
        val path = AutoBowMotionPredictor.predict(level, null, kin, Vec3(-10.0, 4.0, -10.0))
        val future = path.positionAt(16.0)
        assertTrue(future.x < 4.5)
        assertTrue(future.z > 1.5)
    }

    @Test
    fun `steers trajectory toward yaw look direction`() {
        val level = TestCollisionLevel(flatFloor())
        val kin = kinematics {
            pos = Vec3(0.5, 0.0, 0.5)
            vx = 0.26
            yRot = -45.0f
            omega = 2.0
            flags = AutoBowMotionSample.FLAG_ON_GROUND or AutoBowMotionSample.FLAG_SPRINTING
        }
        val path = AutoBowMotionPredictor.predict(level, null, kin, Vec3(-15.0, 1.62, -15.0))
        val future = path.positionAt(12.0)
        assertTrue(future.z > 1.2)
    }

    @Test
    fun `reverts oscillating strafer toward local center`() {
        val level = TestCollisionLevel(flatFloor())
        val kin = kinematics {
            pos = Vec3(1.5, 0.0, 0.5)
            vx = 0.24
            straightness = 0.35
            reversalCount = 3
            confRadius40 = 2.0
            meanX24 = 0.5
            meanZ24 = 0.5
        }
        val path = AutoBowMotionPredictor.predict(level, null, kin, Vec3(0.5, 1.62, -16.0))
        val future = path.positionAt(12.0)
        assertTrue(future.x < 2.2)
    }

    @Test
    fun `pulls melee fighter back toward faced opponent`() {
        val level = TestCollisionLevel(flatFloor())
        val opp = AutoBowNearestOther(pos = Vec3(0.5, 0.0, 5.0), dist = 4.5, vx = 0.0, vz = 0.0)
        val kin = kinematics {
            pos = Vec3(0.5, 0.0, 0.5)
            vz = -0.10
            nearestOther = opp
            airFraction40 = 0.30
        }
        val path = AutoBowMotionPredictor.predict(level, null, kin, Vec3(15.0, 1.62, 3.0))
        val future = path.positionAt(12.0)
        assertTrue(future.z > 0.8)
    }

    @Test
    fun `damps backward knockback motion rapidly when not bridging`() {
        val level = TestCollisionLevel(flatFloor())
        val kin = kinematics {
            pos = Vec3(0.5, 0.0, 0.5)
            vz = -0.32
            flags = AutoBowMotionSample.FLAG_ON_GROUND
        }
        val path = AutoBowMotionPredictor.predict(level, null, kin, Vec3(15.0, 1.62, 0.5))
        val future = path.positionAt(12.0)
        assertTrue(future.z > -1.0)
    }

    @Test
    fun `leads steady bow duel strafer facing shooter at long range`() {
        val level = TestCollisionLevel(flatFloor(minZ = -20, maxZ = 34))
        val kin = kinematics {
            pos = Vec3(0.5, 0.0, 28.5)
            vx = 0.14
            vz = 0.12
            yRot = 180.0f
            flags = AutoBowMotionSample.FLAG_ON_GROUND
        }
        val facingPath = AutoBowMotionPredictor.predict(level, null, kin, Vec3(0.5, 1.62, 0.5))
        val closePath = AutoBowMotionPredictor.predict(level, null, kin, Vec3(0.5, 1.62, 20.5))
        assertTrue(facingPath.positionAt(12.0).x > closePath.positionAt(12.0).x + 0.08)
    }

    @Test
    fun `calibrates static hit probability by stationary duration`() {
        val pos = Vec3(0.5, 0.0, 0.5)
        val settled = AutoBowMotionPredictor.evaluateStaticHitProbability(pos, pos, 20.0, stillTicks = 30)
        val paused = AutoBowMotionPredictor.evaluateStaticHitProbability(pos, pos, 20.0, stillTicks = 4)
        assertTrue(settled > paused + 0.08)
    }

    @Test
    fun `enforces stricter probability floor at extreme bow range`() {
        val nearFloor = AutoBowMotionPredictor.requiredHitProbability(20.0, overheld = 12)
        val farFloor = AutoBowMotionPredictor.requiredHitProbability(48.0, overheld = 12)
        assertTrue(farFloor > nearFloor + 0.25)
    }

    @Test
    fun `solves discrete bow trajectory accurately`() {
        val level = TestCollisionLevel(flatFloor(minZ = -20, maxZ = 32))
        val kin = kinematics {
            pos = Vec3(0.5, 0.0, 25.5)
            vx = 0.25
            yRot = -90.0f
            flags = AutoBowMotionSample.FLAG_ON_GROUND or AutoBowMotionSample.FLAG_SPRINTING
        }
        val source = Vec3(0.5, 1.52, 0.5)
        val path = AutoBowMotionPredictor.predict(level, null, kin, Vec3(0.5, 1.62, 0.5))
        val request = AutoBowArrowRequest(
            source = source,
            shooterVelocity = Vec3.ZERO,
            path = path,
            lead = 1.0,
            trajectoryInfo = TrajectoryInfo.BOW_FULL_PULL,
            clearMode = AutoBowClearMode.ANY,
        )
        val sol = AutoBowArrowSolver.solveDiscreteAim(request, Vec3(0.0, 0.90, 0.0))
        assertNotNull(sol)
        val arrival = AutoBowArrowSolver.arrowPositionAt(
            source = source,
            shooterVelocity = Vec3.ZERO,
            rotation = sol.rotation,
            trajectoryInfo = TrajectoryInfo.BOW_FULL_PULL,
            flightTicks = sol.flightTicks,
        )
        val expected = path.positionAt(1.0 + sol.flightTicks).add(0.0, 0.90, 0.0)
        assertTrue(arrival.distanceTo(expected) < 0.02)
        assertTrue(path.hitProbabilityAtPoint(arrival.subtract(0.0, 0.90, 0.0), 1.0 + sol.flightTicks) > 0.3)
    }

    @Test
    fun `keeps slow medium movement damped without air plummet`() {
        val level = TestCollisionLevel(emptyMap())
        val kin = kinematics {
            pos = Vec3(0.5, 5.0, 0.5)
            vx = 0.10
            flags = AutoBowMotionSample.FLAG_SLOW_MEDIUM
        }
        val path = AutoBowMotionPredictor.predict(level, null, kin, Vec3(0.5, 6.62, -15.0))
        val future = path.positionAt(12.0)
        assertTrue(abs(future.y - 5.0) < 0.1)
    }

    @Test
    fun `predicts well within 1ms cpu budget per tick`() {
        val level = TestCollisionLevel(flatFloor())
        val kin = kinematics {
            pos = Vec3(0.5, 0.0, 0.5)
            vx = 0.27
            vz = 0.05
            yRot = -80.0f
            flags = AutoBowMotionSample.FLAG_ON_GROUND or AutoBowMotionSample.FLAG_SPRINTING
            jumpCount = 2
        }
        val eye = Vec3(-10.0, 4.0, -20.0)
        repeat(200) {
            AutoBowMotionPredictor.predict(level, null, kin, eye)
        }
        val iterations = 400
        val startNanos = System.nanoTime()
        repeat(iterations) {
            AutoBowMotionPredictor.predict(level, null, kin, eye)
        }
        val avgMs = (System.nanoTime() - startNanos) / (iterations * 1_000_000.0)
        assertTrue(avgMs < 1.0)
    }

    companion object {
        @JvmStatic
        @BeforeAll
        fun bootstrap() {
            MinecraftBootstrap.ensureInitialized()
        }
    }
}
