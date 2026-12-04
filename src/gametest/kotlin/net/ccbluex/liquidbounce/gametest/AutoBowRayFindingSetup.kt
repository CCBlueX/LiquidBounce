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

import net.ccbluex.gametest.harness.GameTestScope
import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.Vec3
import java.util.concurrent.TimeUnit

private const val SERVER_SUBMIT_TIMEOUT_SEC = 10L

internal fun GameTestScope.buildShooterPlatform(anchor: BlockPos) {
    onIntegratedServer { level ->
        level.setBlock(anchor.below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL)
    }
    awaitClient("shooter platform synced", SYNC_TIMEOUT_TICKS) { mc ->
        mc.level?.getBlockState(anchor.below())?.isAir == false
    }
}

internal fun GameTestScope.clearShooterPlatform(anchor: BlockPos) {
    onIntegratedServer { level ->
        level.setBlock(anchor.below(), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL)
    }
    ticks(2)
}

internal fun GameTestScope.positionShooter(anchor: BlockPos) {
    val targetX = anchor.x + 0.5
    val targetY = anchor.y.toDouble()
    val targetZ = anchor.z + 0.5
    onIntegratedServer { level ->
        val serverPlayer = level.players().first()
        serverPlayer.abilities.flying = false
        serverPlayer.onUpdateAbilities()
        serverPlayer.setPos(targetX, targetY, targetZ)
        serverPlayer.deltaMovement = Vec3.ZERO
        serverPlayer.setOnGround(true)
        serverPlayer.connection.teleport(targetX, targetY, targetZ, 0.0f, 0.0f)
    }
    awaitClient("shooter positioned on platform", SYNC_TIMEOUT_TICKS) { mc ->
        val p = mc.player ?: return@awaitClient false
        p.position().distanceToSqr(Vec3(targetX, targetY, targetZ)) < 0.01 &&
            p.deltaMovement.horizontalDistanceSqr() < 1e-4
    }
    ticks(2)
}

internal fun GameTestScope.placeScenarioObstacles(
    shooterAnchor: BlockPos,
    scenario: RayFindingScenario,
): Set<BlockPos> {
    if (scenario.obstacles.isEmpty()) return emptySet()

    val blockMap = LinkedHashMap<BlockPos, BlockState>()
    for (box in scenario.obstacles) {
        box.forEachPos(shooterAnchor) { pos, state -> blockMap[pos] = state }
    }
    for (cutout in scenario.cutouts) {
        cutout.forEachPos(shooterAnchor) { pos, _ -> blockMap.remove(pos) }
    }
    if (blockMap.isEmpty()) return emptySet()

    onIntegratedServer { level ->
        for ((pos, state) in blockMap) {
            level.setBlock(pos, state, Block.UPDATE_ALL)
        }
    }

    val keys = blockMap.keys
    val firstCheck = keys.first()
    val lastCheck = keys.last()
    awaitClient("obstacles synced for ${scenario.name}", SYNC_TIMEOUT_TICKS) { mc ->
        val lvl = mc.level ?: return@awaitClient false
        !lvl.getBlockState(firstCheck).isAir && !lvl.getBlockState(lastCheck).isAir
    }
    ticks(1)
    return keys.toSet()
}

internal fun GameTestScope.clearScenarioObstacles(placedBlocks: Set<BlockPos>) {
    if (placedBlocks.isEmpty()) return
    onIntegratedServer { level ->
        for (pos in placedBlocks) {
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL)
        }
    }
    val sampleCheck = placedBlocks.first()
    val lastCheck = placedBlocks.last()
    awaitClient("obstacles cleared", SYNC_TIMEOUT_TICKS) { mc ->
        val lvl = mc.level ?: return@awaitClient false
        lvl.getBlockState(sampleCheck).isAir && lvl.getBlockState(lastCheck).isAir
    }
}

internal fun GameTestScope.onIntegratedServer(action: (ServerLevel) -> Unit) {
    val server = client { mc ->
        checkNotNull(mc.singleplayerServer) { "Integrated server is not running" }
    }
    val future = server.submit {
        val level = server.overworld()
        action(level)
    }
    var waited = 0
    while (!future.isDone && waited < SYNC_TIMEOUT_TICKS) {
        ticks(1)
        waited++
    }
    check(future.isDone) { "Integrated server task did not complete within $SYNC_TIMEOUT_TICKS ticks" }
    future.get(SERVER_SUBMIT_TIMEOUT_SEC, TimeUnit.SECONDS)
}
