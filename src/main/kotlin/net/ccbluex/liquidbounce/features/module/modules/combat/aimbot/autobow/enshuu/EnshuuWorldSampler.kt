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
package net.ccbluex.liquidbounce.features.module.modules.combat.aimbot.autobow.enshuu

import it.unimi.dsi.fastutil.ints.Int2BooleanOpenHashMap
import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap
import net.ccbluex.liquidbounce.event.events.BlockChangeEvent
import net.ccbluex.liquidbounce.event.events.PacketEvent
import net.ccbluex.liquidbounce.event.events.TransferOrigin
import net.ccbluex.liquidbounce.features.module.modules.combat.aimbot.autobow.enshuu.EnshuuInferenceClient.BEV_CELLS
import net.ccbluex.liquidbounce.features.module.modules.combat.aimbot.autobow.enshuu.EnshuuInferenceClient.BIT_DID_PLACE_BLOCK
import net.ccbluex.liquidbounce.features.module.modules.combat.aimbot.autobow.enshuu.EnshuuInferenceClient.BIT_EFFECT_JUMP_BOOST
import net.ccbluex.liquidbounce.features.module.modules.combat.aimbot.autobow.enshuu.EnshuuInferenceClient.BIT_EFFECT_SLOWNESS
import net.ccbluex.liquidbounce.features.module.modules.combat.aimbot.autobow.enshuu.EnshuuInferenceClient.BIT_EFFECT_SPEED
import net.ccbluex.liquidbounce.features.module.modules.combat.aimbot.autobow.enshuu.EnshuuInferenceClient.BIT_ON_GROUND
import net.ccbluex.liquidbounce.features.module.modules.combat.aimbot.autobow.enshuu.EnshuuInferenceClient.BIT_RECORDING_PLAYER
import net.ccbluex.liquidbounce.features.module.modules.combat.aimbot.autobow.enshuu.EnshuuInferenceClient.BIT_SNEAKING
import net.ccbluex.liquidbounce.features.module.modules.combat.aimbot.autobow.enshuu.EnshuuInferenceClient.BIT_SPRINTING
import net.ccbluex.liquidbounce.features.module.modules.combat.aimbot.autobow.enshuu.EnshuuInferenceClient.BIT_SWINGING
import net.ccbluex.liquidbounce.features.module.modules.combat.aimbot.autobow.enshuu.EnshuuInferenceClient.BIT_USING_ITEM
import net.ccbluex.liquidbounce.features.module.modules.combat.aimbot.autobow.enshuu.EnshuuInferenceClient.BIT_WAS_HIT
import net.ccbluex.liquidbounce.features.module.modules.combat.aimbot.autobow.enshuu.EnshuuInferenceClient.ENT_ITEM_EQUIP
import net.ccbluex.liquidbounce.features.module.modules.combat.aimbot.autobow.enshuu.EnshuuInferenceClient.ENT_ITEM_RESOURCE
import net.ccbluex.liquidbounce.features.module.modules.combat.aimbot.autobow.enshuu.EnshuuInferenceClient.EntityTick
import net.ccbluex.liquidbounce.features.module.modules.combat.aimbot.autobow.enshuu.EnshuuInferenceClient.PlayerTick
import net.ccbluex.liquidbounce.features.module.modules.combat.aimbot.autobow.enshuu.EnshuuInferenceClient.TargetMapInput
import net.ccbluex.liquidbounce.features.module.modules.combat.aimbot.autobow.enshuu.EnshuuInferenceClient.TickFrame
import net.ccbluex.liquidbounce.features.module.modules.combat.aimbot.autobow.enshuu.EnshuuInferenceClient.VOXEL_CELLS
import net.ccbluex.liquidbounce.injection.mixins.minecraft.entity.MixinColorParticleOptionAccessor
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.client.player.LocalPlayer
import net.minecraft.core.BlockPos
import net.minecraft.core.particles.ColorParticleOption
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket
import net.minecraft.network.syncher.EntityDataAccessor
import net.minecraft.world.effect.MobEffects
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Stateful game-thread sampler producing `TickFrame` and world-axis-aligned `TargetMapInput`
 * matching Enshuu-Neo's training collector (`WorldState.java`) and protocol (`INFERENCE_PROTOCOL.md`).
 *
 * All methods MUST run on the Minecraft client/game thread.
 */
@Suppress("MagicNumber", "TooManyFunctions")
internal class EnshuuWorldSampler {

    var currentTick: Int = 0
        private set

    private data class RecentPlacement(val x: Int, val y: Int, val z: Int, val tick: Int, var consumed: Boolean = false)

    private val prevHurtTime = Int2IntOpenHashMap().apply { defaultReturnValue(0) }
    private val prevSwinging = Int2BooleanOpenHashMap().apply { defaultReturnValue(false) }
    private val lastSwingTick = Int2IntOpenHashMap().apply { defaultReturnValue(-1000) }
    private val lastSwingHeldBlock = Int2BooleanOpenHashMap().apply { defaultReturnValue(false) }
    private val remoteEffectMask = Int2IntOpenHashMap().apply { defaultReturnValue(0) }
    private val recentPlacements = ArrayDeque<RecentPlacement>(32)

    // Reusable map scratch buffers (avoid per-cycle allocations)
    private val mutablePos = BlockPos.MutableBlockPos()
    private val floorBuf = ShortArray(BEV_CELLS)
    private val ceilBuf = ShortArray(BEV_CELLS)
    private val poiBuf = ByteArray(BEV_CELLS)
    private val bevFlagsBuf = ByteArray(BEV_CELLS)
    private val voxelBuf = ByteArray(VOXEL_CELLS)
    private val columnPlayerPoi = Long2IntOpenHashMap()
    private val blockItemPoi = Long2IntOpenHashMap()
    private val columnItemPoi = Long2IntOpenHashMap()

    fun reset() {
        currentTick = 0
        prevHurtTime.clear()
        prevSwinging.clear()
        lastSwingTick.clear()
        lastSwingHeldBlock.clear()
        remoteEffectMask.clear()
        recentPlacements.clear()
    }

    fun onPacket(event: PacketEvent) {
        if (event.origin != TransferOrigin.INCOMING) return
        val pkt = event.packet as? ClientboundSetEntityDataPacket ?: return
        val effectDataId = EFFECT_PARTICLES_DATA_ID

        for (dv in pkt.packedItems) {
            val value = dv.value() as? List<*> ?: continue
            val idMatch = effectDataId >= 0 && dv.id == effectDataId
            if (idMatch || value.any { it is ColorParticleOption }) {
                remoteEffectMask.put(pkt.id, decodeEffectParticlesMask(value))
            }
        }
    }

    private fun decodeEffectParticlesMask(particles: List<*>): Int {
        val tables = EnshuuClassifiers.tables
        var mask = 0
        for (elem in particles) {
            if (elem !is ColorParticleOption) continue
            val rgb = (elem as MixinColorParticleOptionAccessor).color
            val r = (rgb shr 16) and 0xFF
            val g = (rgb shr 8) and 0xFF
            val b = rgb and 0xFF
            if (EnshuuClassifiers.rgbMatch(r, g, b, tables.speedRgb)) mask = mask or 1
            if (EnshuuClassifiers.rgbMatch(r, g, b, tables.slownessRgb)) mask = mask or 2
            if (EnshuuClassifiers.rgbMatch(r, g, b, tables.jumpBoostRgb)) mask = mask or 4
        }
        return mask
    }

    fun onBlockChange(event: BlockChangeEvent) {
        if (!event.newState.isAir) {
            val pos = event.blockPos
            recentPlacements.addLast(RecentPlacement(pos.x, pos.y, pos.z, currentTick))
            if (recentPlacements.size > 32) {
                recentPlacements.removeFirst()
            }
        }
    }

    fun captureTickFrame(world: ClientLevel, localPlayer: LocalPlayer): TickFrame {
        currentTick++
        while (recentPlacements.isNotEmpty() && currentTick - recentPlacements.first().tick > 4) {
            recentPlacements.removeFirst()
        }

        val livingPlayers = collectLivingPlayers(world)
        val placedPlayerIds = attributeRecentPlacements(livingPlayers)
        val playerTicks = livingPlayers.map { p -> buildPlayerTick(p, localPlayer, placedPlayerIds.get(p.id)) }
        val entityTicks = collectNearbyEntities(world, localPlayer)

        return TickFrame(currentTick, playerTicks, entityTicks)
    }

    private fun collectLivingPlayers(world: ClientLevel): List<Player> {
        val living = ArrayList<Player>(32)
        for (p in world.players()) {
            if (p.isRemoved || !p.isAlive || p.isSpectator) continue
            living.add(p)
            val swingNow = p.isSwinging || p.getSwingAnimation(1.0f) > 0f
            if (swingNow && !prevSwinging.get(p.id)) {
                lastSwingTick.put(p.id, currentTick)
                lastSwingHeldBlock.put(p.id, isHoldingBlockOrSpecial(p))
            }
            prevSwinging.put(p.id, swingNow)
        }
        return living
    }

    private fun isHoldingBlockOrSpecial(p: Player): Boolean {
        val mainCat = EnshuuClassifiers.classifyHeldItem(p.mainHandItem)
        val offCat = EnshuuClassifiers.classifyHeldItem(p.offhandItem)
        return mainCat == EnshuuClassifiers.ITEM_BLOCK
            || offCat == EnshuuClassifiers.ITEM_BLOCK
            || mainCat == EnshuuClassifiers.ITEM_TNT_SPECIAL
    }

    private fun attributeRecentPlacements(livingPlayers: List<Player>): Int2BooleanOpenHashMap {
        val placed = Int2BooleanOpenHashMap()
        for (rp in recentPlacements) {
            if (rp.consumed || (currentTick - rp.tick) > 2) continue
            val ownerId = findBestPlacementOwner(rp, livingPlayers)
            if (ownerId != -1) {
                placed.put(ownerId, true)
                rp.consumed = true
            }
        }
        return placed
    }

    private fun findBestPlacementOwner(rp: RecentPlacement, livingPlayers: List<Player>): Int {
        var bestId = -1
        var bestDistSq = 5.5 * 5.5
        val bx = rp.x + 0.5
        val by = rp.y + 0.5
        val bz = rp.z + 0.5

        for (p in livingPlayers) {
            if ((currentTick - lastSwingTick.get(p.id)) > 2) continue
            if (!lastSwingHeldBlock.get(p.id) && !isHoldingBlockOrSpecial(p)) continue

            val eyeY = p.y + if (p.isShiftKeyDown) 1.27 else 1.62
            val dx = bx - p.x
            val dy = by - eyeY
            val dz = bz - p.z
            val dSq = dx * dx + dy * dy + dz * dz
            if (dSq > bestDistSq || dSq < 1e-6) continue

            if (lookDot(p, dx, dy, dz, dSq) > 0.3) {
                bestDistSq = dSq
                bestId = p.id
            }
        }
        return bestId
    }

    private fun lookDot(p: Player, dx: Double, dy: Double, dz: Double, dSq: Double): Double {
        val yawRad = Math.toRadians(p.yHeadRot.toDouble())
        val pitchRad = Math.toRadians(p.xRot.toDouble())
        val cosP = cos(pitchRad)
        val lookX = -sin(yawRad) * cosP
        val lookY = -sin(pitchRad)
        val lookZ = cos(yawRad) * cosP
        return (dx * lookX + dy * lookY + dz * lookZ) / sqrt(dSq)
    }

    private fun buildPlayerTick(p: Player, localPlayer: LocalPlayer, didPlaceBlock: Boolean): PlayerTick {
        val isRec = p === localPlayer
        val swingNow = p.isSwinging || p.getSwingAnimation(1.0f) > 0f
        val swingProg = if (p.isSwinging) (1.0f - p.getSwingAnimation(1.0f)).coerceIn(0.01f, 1.0f) else 0.0f
        val prevHurt = prevHurtTime.get(p.id)
        val wasHit = p.hurtTime > 0 && p.hurtTime > prevHurt
        prevHurtTime.put(p.id, p.hurtTime)

        val bits = computeStateBits(p, isRec, swingNow, wasHit, didPlaceBlock)
        return PlayerTick(
            p.id,
            p.x,
            p.y,
            p.z,
            p.yHeadRot,
            p.xRot,
            swingProg,
            (p.hurtTime / 10.0f).coerceIn(0.0f, 1.0f),
            EnshuuClassifiers.computeArmorPoints(p),
            bits,
            EnshuuClassifiers.classifyHeldItem(p.mainHandItem),
            EnshuuClassifiers.classifyHeldItem(p.offhandItem),
        )
    }

    private fun computeStateBits(
        p: Player,
        isRec: Boolean,
        swingNow: Boolean,
        wasHit: Boolean,
        didPlaceBlock: Boolean,
    ): Int {
        val effectMask = if (isRec) localEffectMask(p) else remoteEffectMask.get(p.id)
        var bits = 0
        if (p.onGround()) bits = bits or BIT_ON_GROUND
        if (p.isShiftKeyDown) bits = bits or BIT_SNEAKING
        if (p.isSprinting) bits = bits or BIT_SPRINTING
        if (p.isUsingItem) bits = bits or BIT_USING_ITEM
        if (swingNow) bits = bits or BIT_SWINGING
        if (wasHit) bits = bits or BIT_WAS_HIT
        if (didPlaceBlock) bits = bits or BIT_DID_PLACE_BLOCK
        if (isRec) bits = bits or BIT_RECORDING_PLAYER
        if ((effectMask and 1) != 0) bits = bits or BIT_EFFECT_SPEED
        if ((effectMask and 2) != 0) bits = bits or BIT_EFFECT_SLOWNESS
        if ((effectMask and 4) != 0) bits = bits or BIT_EFFECT_JUMP_BOOST
        return bits
    }

    private fun localEffectMask(p: Player): Int {
        var mask = 0
        if (p.hasEffect(MobEffects.SPEED)) mask = mask or 1
        if (p.hasEffect(MobEffects.SLOWNESS)) mask = mask or 2
        if (p.hasEffect(MobEffects.JUMP_BOOST)) mask = mask or 4
        return mask
    }

    private fun collectNearbyEntities(world: ClientLevel, localPlayer: LocalPlayer): List<EntityTick> {
        val result = ArrayList<EntityTick>(32)
        for (entity in world.entitiesForRendering()) {
            if (entity.isRemoved || !entity.isAlive || entity is Player) continue
            val eType = EnshuuClassifiers.classifyEntityType(entity)
            if (eType == 0) continue

            val isItem = eType == ENT_ITEM_RESOURCE || eType == ENT_ITEM_EQUIP
            val maxDistSq = if (isItem) ITEM_RADIUS_SQ else PROJ_RADIUS_SQ
            if (entity.distanceToSqr(localPlayer) > maxDistSq) continue

            val dm = entity.deltaMovement
            result.add(
                EntityTick(
                    entity.id,
                    eType,
                    entity.x,
                    entity.y,
                    entity.z,
                    (dm.x * 20.0).toFloat(),
                    (dm.y * 20.0).toFloat(),
                    (dm.z * 20.0).toFloat(),
                    entity.yRot,
                    entity.xRot,
                )
            )
        }
        return result
    }

    /**
     * Sample world-axis-aligned 41x41 BEV and 13x9x13 Voxel maps around `target`.
     * Server rotates them cleanly by `quantize_yaw_90(target.yaw)`.
     */
    fun sampleWorldAlignedMaps(world: ClientLevel, target: Player, gamemodeId: Int): TargetMapInput {
        val tables = EnshuuClassifiers.tables
        populateItemAndPlayerPois(world, target)

        val bx = fastFloor(target.x)
        val by = fastFloor(target.y)
        val bz = fastFloor(target.z)
        val py = target.y
        val sneakEyeOff = if (target.isShiftKeyDown) 1.27 else 1.62
        val eyeBlockY = fastFloor(py + sneakEyeOff)

        var bevIdx = 0
        for (dz in -20..20) {
            val wz = bz + dz
            for (dx in -20..20) {
                sampleBevCell(world, py, by, sneakEyeOff, eyeBlockY, bx + dx, wz, dx, dz, bevIdx, tables)
                bevIdx++
            }
        }

        fillVoxelGrid(world, bx, by, bz, tables.stateToVoxelClass)

        return TargetMapInput(
            target.id,
            gamemodeId,
            floorBuf.clone(),
            ceilBuf.clone(),
            poiBuf.clone(),
            bevFlagsBuf.clone(),
            voxelBuf.clone(),
        )
    }

    private fun populateItemAndPlayerPois(world: ClientLevel, target: Player) {
        blockItemPoi.clear()
        columnItemPoi.clear()
        columnPlayerPoi.clear()
        populatePlayerPois(world, target)
        populateItemPois(world, target)
    }

    private fun populatePlayerPois(world: ClientLevel, target: Player) {
        for (p in world.players()) {
            if (!p.isRemoved && p.isAlive && !p.isSpectator && p !== target) {
                columnPlayerPoi.put(packXZ(fastFloor(p.x), fastFloor(p.z)), 1)
            }
        }
    }

    private fun populateItemPois(world: ClientLevel, target: Player) {
        for (entity in world.entitiesForRendering()) {
            if (entity.isRemoved || !entity.isAlive || entity.distanceToSqr(target) > ITEM_RADIUS_SQ) continue
            val eType = EnshuuClassifiers.classifyEntityType(entity)
            if (eType != ENT_ITEM_RESOURCE && eType != ENT_ITEM_EQUIP) continue
            recordItemPoi(entity.x, entity.y, entity.z, eType)
        }
    }

    private fun recordItemPoi(x: Double, y: Double, z: Double, eType: Int) {
        val ibx = fastFloor(x)
        val iby = fastFloor(y)
        val ibz = fastFloor(z)
        val cls = if (eType == ENT_ITEM_RESOURCE) {
            EnshuuClassifiers.ITEM_RESOURCE
        } else {
            EnshuuClassifiers.ITEM_OTHER_EQUIP
        }
        val bKey = BlockPos.asLong(ibx, iby, ibz)
        if (cls > blockItemPoi.get(bKey)) blockItemPoi.put(bKey, cls)
        val cKey = packXZ(ibx, ibz)
        if (cls > columnItemPoi.get(cKey)) columnItemPoi.put(cKey, cls)
    }

    @Suppress("LongParameterList")
    private fun sampleBevCell(
        world: ClientLevel,
        py: Double,
        by: Int,
        sneakEyeOff: Double,
        eyeBlockY: Int,
        wx: Int,
        wz: Int,
        dx: Int,
        dz: Int,
        bevIdx: Int,
        tables: EnshuuClassifiers.BlockLookupTables,
    ) {
        val (floorDist, foundFloor, hitAnySolid) = scanFloorOffset(world, py, wx, wz, tables)
        floorBuf[bevIdx] = toFixed16(floorDist.coerceIn(-10.0, 14.0))

        val ceilDist = scanCeilOffset(world, py, sneakEyeOff, floorDist, foundFloor, hitAnySolid, wx, wz, tables)
        ceilBuf[bevIdx] = toFixed16(ceilDist.coerceIn(0.0, 4.0))

        val poiCenterY = if (foundFloor) fastFloor(py + floorDist) else by
        scanPoiAndFlags(world, eyeBlockY, poiCenterY, wx, wz, dx, dz, bevIdx, tables)
    }

    private data class FloorScanResult(val floorDist: Double, val foundFloor: Boolean, val hitAnySolid: Boolean)

    private fun scanFloorOffset(
        world: ClientLevel,
        py: Double,
        wx: Int,
        wz: Int,
        tables: EnshuuClassifiers.BlockLookupTables,
    ): FloorScanResult {
        val floorStart = fastFloor(py + 1.5)
        val floorEnd = fastFloor(py - 10.0)
        val elevEnd = fastFloor(py + 14.0)
        var hitAnySolid = false

        for (y in floorStart downTo floorEnd) {
            val sid = getBlockStateId(world, wx, y, wz)
            if (sid == 0 || !tables.stateHasCollision[sid]) continue
            hitAnySolid = true
            val topY = y + tables.stateMaxY[sid].toDouble()
            if (topY <= py + 1.501 && hasWalkableHeadroom(world, wx, wz, topY, tables)) {
                return FloorScanResult(topY - py, foundFloor = true, hitAnySolid = true)
            }
        }
        for (y in floorStart..elevEnd) {
            val sid = getBlockStateId(world, wx, y, wz)
            if (sid == 0 || !tables.stateHasCollision[sid]) continue
            hitAnySolid = true
            val topY = y + tables.stateMaxY[sid].toDouble()
            if (topY > py + 1.5 && topY <= py + 14.001 && hasWalkableHeadroom(world, wx, wz, topY, tables)) {
                return FloorScanResult(topY - py, foundFloor = true, hitAnySolid = true)
            }
        }
        return FloorScanResult(if (hitAnySolid) 14.0 else -10.0, foundFloor = false, hitAnySolid = hitAnySolid)
    }

    @Suppress("LongParameterList")
    private fun scanCeilOffset(
        world: ClientLevel,
        py: Double,
        sneakEyeOff: Double,
        floorDist: Double,
        foundFloor: Boolean,
        hitAnySolid: Boolean,
        wx: Int,
        wz: Int,
        tables: EnshuuClassifiers.BlockLookupTables,
    ): Double {
        if (!foundFloor) {
            return if (hitAnySolid) 0.0 else 4.0
        }
        val localHeadY = (py + floorDist) + sneakEyeOff
        val localCeilStart = fastFloor(localHeadY)
        val localCeilEnd = fastFloor(localHeadY + 4.0)
        for (y in localCeilStart..localCeilEnd) {
            val sid = getBlockStateId(world, wx, y, wz)
            if (sid == 0 || !tables.stateHasCollision[sid]) continue
            val botY = y + tables.stateMinY[sid].toDouble()
            if (botY >= localHeadY - 0.001) {
                return botY - localHeadY
            }
            if (y + tables.stateMaxY[sid].toDouble() > localHeadY) {
                return 0.0
            }
        }
        return 4.0
    }

    @Suppress("LongParameterList")
    private fun scanPoiAndFlags(
        world: ClientLevel,
        eyeBlockY: Int,
        poiCenterY: Int,
        wx: Int,
        wz: Int,
        dx: Int,
        dz: Int,
        bevIdx: Int,
        tables: EnshuuClassifiers.BlockLookupTables,
    ) {
        var bestPoi = initialColumnPoi(packXZ(wx, wz), dx == 0 && dz == 0)
        var bflags = 0

        for (ody in -2..2) {
            val sid = getBlockStateId(world, wx, poiCenterY + ody, wz)
            if (sid == 0) continue
            if (tables.stateIsWater[sid]) bflags = bflags or 1
            if (tables.stateIsLava[sid]) bflags = bflags or 2
            bestPoi = maxOf(bestPoi, tables.stateToBevPoi[sid].toInt() and 0xFF)
        }

        val eyeSid = getBlockStateId(world, wx, eyeBlockY, wz)
        if (eyeSid != 0 && tables.stateHasCollision[eyeSid]) {
            bflags = bflags or 4
        }

        poiBuf[bevIdx] = bestPoi.toByte()
        bevFlagsBuf[bevIdx] = bflags.toByte()
    }

    private fun initialColumnPoi(colKey: Long, isCenter: Boolean): Int {
        if (!isCenter && columnPlayerPoi.get(colKey) != 0) {
            return EnshuuClassifiers.OTHER_PLAYER
        }
        return columnItemPoi.get(colKey)
    }

    private fun fillVoxelGrid(world: ClientLevel, bx: Int, by: Int, bz: Int, sToVox: ByteArray) {
        var voxIdx = 0
        for (dz in -6..6) {
            for (dy in -4..4) {
                voxIdx = fillVoxelRowX(world, bx, by + dy, bz + dz, voxIdx, sToVox)
            }
        }
    }

    @Suppress("LongParameterList")
    private fun fillVoxelRowX(
        world: ClientLevel,
        bx: Int,
        wy: Int,
        wz: Int,
        startIdx: Int,
        sToVox: ByteArray,
    ): Int {
        var idx = startIdx
        for (dx in -6..6) {
            voxelBuf[idx++] = sampleVoxelClass(world, bx + dx, wy, wz, sToVox).toByte()
        }
        return idx
    }

    private fun sampleVoxelClass(world: ClientLevel, wx: Int, wy: Int, wz: Int, sToVox: ByteArray): Int {
        val sid = getBlockStateId(world, wx, wy, wz)
        val cls = sToVox[sid].toInt() and 0xFF
        if (cls != EnshuuClassifiers.AIR_NONE) return cls
        return blockItemPoi.get(BlockPos.asLong(wx, wy, wz))
    }

    private fun hasWalkableHeadroom(
        world: ClientLevel,
        wx: Int,
        wz: Int,
        topY: Double,
        tables: EnshuuClassifiers.BlockLookupTables,
    ): Boolean {
        val startCy = fastFloor(topY + 0.02)
        val endCy = fastFloor(topY + 1.45)
        for (cy in startCy..endCy) {
            val csid = getBlockStateId(world, wx, cy, wz)
            if (csid == 0 || !tables.stateHasCollision[csid]) continue
            val vcls = tables.stateToVoxelClass[csid].toInt() and 0xFF
            if (vcls == EnshuuClassifiers.DOOR_GATE_TRAPDOOR || vcls == EnshuuClassifiers.CLIMBABLE) {
                continue
            }
            val bot = cy + tables.stateMinY[csid]
            val top = cy + tables.stateMaxY[csid]
            if (top > topY + 0.02 && bot < topY + 1.45) {
                return false
            }
        }
        return true
    }

    private fun getBlockStateId(world: ClientLevel, x: Int, y: Int, z: Int): Int {
        if (y < world.minY || y > world.maxY) return 0
        mutablePos.set(x, y, z)
        val state: BlockState = world.getBlockState(mutablePos)
        if (state.block === Blocks.AIR) return 0
        return EnshuuClassifiers.stateId(state)
    }

    private companion object {
        const val ITEM_RADIUS_SQ = 24.0 * 24.0
        const val PROJ_RADIUS_SQ = 64.0 * 64.0

        val EFFECT_PARTICLES_DATA_ID: Int by lazy {
            @Suppress("TooGenericExceptionCaught")
            try {
                val f = LivingEntity::class.java.getDeclaredField("DATA_EFFECT_PARTICLES")
                f.isAccessible = true
                (f.get(null) as? EntityDataAccessor<*>)?.id ?: -1
            } catch (_: Throwable) {
                -1
            }
        }

        fun fastFloor(v: Double): Int = floor(v).toInt()

        fun packXZ(x: Int, z: Int): Long =
            (x.toLong() shl 32) or (z.toLong() and 0xFFFFFFFFL)

        fun toFixed16(dist: Double): Short {
            val scaled = (dist * 256.0).roundToInt()
            return scaled.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
    }
}
