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

import com.google.gson.JsonArray
import net.ccbluex.gametest.harness.GameTestScope
import net.ccbluex.liquidbounce.config.gson.util.GSON_DEFAULT
import net.ccbluex.liquidbounce.config.types.group.ValueGroup
import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.InteractionHand
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EntitySpawnReason
import net.minecraft.world.entity.EntityTypes
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.phys.Vec3
import java.util.concurrent.TimeUnit
import kotlin.math.abs

private const val EMP_SYNC_TIMEOUT = 40
private const val EMP_SERVER_TIMEOUT_SEC = 10L

internal fun GameTestScope.buildPlatform(anchor: BlockPos) {
    onServer { level ->
        level.setBlock(anchor.below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL)
    }
    awaitClient("platform synced", EMP_SYNC_TIMEOUT) { mc ->
        mc.level?.getBlockState(anchor.below())?.isAir == false
    }
}

internal fun GameTestScope.clearPlatform(anchor: BlockPos) {
    onServer { level ->
        level.setBlock(anchor.below(), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL)
    }
    ticks(2)
}

internal fun GameTestScope.positionPlayer(anchor: BlockPos, yaw: Float, pitch: Float) {
    val tx = anchor.x + 0.5
    val ty = anchor.y.toDouble()
    val tz = anchor.z + 0.5
    onServer { level ->
        val p = level.players().first()
        p.setPos(tx, ty, tz)
        p.deltaMovement = Vec3.ZERO
        p.setOnGround(true)
        p.connection.teleport(tx, ty, tz, yaw, pitch)
    }
    awaitClient("player positioned", EMP_SYNC_TIMEOUT) { mc ->
        val p = mc.player ?: return@awaitClient false
        p.position().distanceToSqr(Vec3(tx, ty, tz)) < 0.01 &&
            abs(p.xRot - pitch) < 1.0f
    }
    ticks(2)
}

internal fun GameTestScope.giveBowAndArrows() {
    onServer { level ->
        val p = level.players().first()
        p.inventory.clearContent()
        p.setItemInHand(InteractionHand.MAIN_HAND, ItemStack(Items.BOW))
        p.inventory.add(ItemStack(Items.ARROW, 64))
    }
    awaitClient("bow and arrows in inventory", EMP_SYNC_TIMEOUT) { mc ->
        val p = mc.player ?: return@awaitClient false
        p.mainHandItem.item == Items.BOW && p.inventory.countItem(Items.ARROW) >= 16
    }
}

internal fun GameTestScope.spawnStandingHusk(pos: Vec3): Int {
    var id = -1
    onServer { level ->
        val husk = checkNotNull(EntityTypes.HUSK.create(level, EntitySpawnReason.COMMAND))
        husk.isNoAi = true
        husk.isNoGravity = true
        husk.isSilent = true
        husk.setPos(pos.x, pos.y, pos.z)
        level.addFreshEntity(husk)
        id = husk.id
    }
    awaitClient("husk synced", EMP_SYNC_TIMEOUT) { mc ->
        val e = mc.level?.getEntity(id) ?: return@awaitClient false
        e.position().distanceToSqr(pos) < 0.05
    }
    return id
}

internal fun GameTestScope.moveEntityOnServer(entityId: Int, pos: Vec3, vel: Vec3) {
    onServer { level ->
        val e = level.getEntity(entityId) ?: return@onServer
        e.setPos(pos.x, pos.y, pos.z)
        e.deltaMovement = vel
    }
}

internal fun GameTestScope.removeEntity(entityId: Int) {
    if (entityId < 0) return
    onServer { level ->
        level.getEntity(entityId)?.remove(Entity.RemovalReason.DISCARDED)
    }
    awaitClient("entity removed", EMP_SYNC_TIMEOUT) { mc ->
        mc.level?.getEntity(entityId) == null
    }
}

internal fun ValueGroup.setChildValue(name: String, rawValue: String) {
    val value = inner.first { it.name.equals(name, ignoreCase = true) }
    value.setByString(rawValue)
}

internal fun ValueGroup.setMultiEnumValue(name: String, items: List<String>) {
    val value = inner.first { it.name.equals(name, ignoreCase = true) }
    val arr = JsonArray()
    items.forEach { arr.add(it) }
    value.deserializeFrom(GSON_DEFAULT, arr)
}

internal fun ValueGroup.setNestedByNameContains(substring: String, rawValue: String) {
    for (child in inner) {
        if (child is ValueGroup) {
            child.setNestedByNameContains(substring, rawValue)
        } else if (child.name.contains(substring, ignoreCase = true)) {
            runCatching { child.setByString(rawValue) }
        }
    }
}

internal fun GameTestScope.onServer(action: (ServerLevel) -> Unit) {
    val server = client { mc ->
        checkNotNull(mc.singleplayerServer) { "Integrated server is not running" }
    }
    val future = server.submit {
        action(server.overworld())
    }
    var waited = 0
    while (!future.isDone && waited < EMP_SYNC_TIMEOUT) {
        ticks(1)
        waited++
    }
    check(future.isDone) { "Integrated server task timed out" }
    future.get(EMP_SERVER_TIMEOUT_SEC, TimeUnit.SECONDS)
}
