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
import net.ccbluex.gametest.harness.SingleplayerGameTest
import net.ccbluex.gametest.harness.action.awaitServer
import net.ccbluex.gametest.harness.action.fill
import net.ccbluex.liquidbounce.features.module.modules.movement.speed.ModuleSpeed
import net.ccbluex.liquidbounce.features.module.modules.movement.speed.SpeedYawOffset
import net.ccbluex.liquidbounce.gametest.harness.configure
import net.ccbluex.liquidbounce.gametest.harness.enable
import net.ccbluex.liquidbounce.utils.aiming.RotationManager
import net.ccbluex.liquidbounce.utils.aiming.RotationTarget
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.aiming.features.MovementCorrection
import net.ccbluex.liquidbounce.utils.kotlin.Priority
import net.minecraft.core.BlockPos
import net.minecraft.util.Mth
import kotlin.math.abs

private data class BoatPose(val x: Double, val z: Double, val yRot: Float)

class SpeedYawOffsetBoatGameTest : SingleplayerGameTest({
    context.restoring(ModuleSpeed) {
        val y = origin.y
        run("gamemode creative $playerName")
        fill(BlockPos(-6, y - 2, -6), BlockPos(46, y - 2, 6), "minecraft:stone")
        fill(BlockPos(-6, y - 1, -6), BlockPos(46, y - 1, 6), "minecraft:stone")
        fill(BlockPos(-6, y, -6), BlockPos(46, y + 3, 6), "minecraft:air")
        fill(BlockPos(-4, y - 1, -4), BlockPos(44, y - 1, 4), "minecraft:water")
        awaitServer("block 44 ${y - 1} 0 minecraft:water")
        run("tp $playerName 0.5 $y 0.5 -90 0")
        run("summon minecraft:oak_boat 0.5 ${y - 0.4} 0.5 {Rotation:[-90f,0f]}")
        run("ride $playerName mount @e[type=minecraft:oak_boat,limit=1,sort=nearest]")
        awaitClient("player mounted in boat") { it.player?.isPassenger == true && it.player?.vehicle != null }
        ticks(10)

        try {
            assertYawOffsetSkippedInBoat()
            assertSilentRotationDoesNotSteerBoat()
        } finally {
            input.releaseKey { it.keyUp }
            run("ride $playerName dismount")
            run("kill @e[type=minecraft:oak_boat]")
        }
    }
})

private fun GameTestScope.assertYawOffsetSkippedInBoat() {
    enable(ModuleSpeed)
    configure(SpeedYawOffset, "Enabled" to true, "YawOffsetMode" to "Air")

    val start = boatPose()
    input.holdKey { it.keyUp }
    try {
        repeat(40) {
            ticks(1)
            client {
                check(!SpeedYawOffset.running) { "SpeedYawOffset stayed active while riding" }
                check(RotationManager.currentRotation == null) {
                    "Unexpected rotation ${RotationManager.currentRotation} while riding"
                }
            }
        }
    } finally {
        input.releaseKey { it.keyUp }
    }

    val end = boatPose()
    check(end.x - start.x > 3.0) { "Boat did not advance east: start=$start, end=$end" }
    assertStraightCourse(start, end, "YawOffset enabled")
}

private fun GameTestScope.assertSilentRotationDoesNotSteerBoat() {
    val start = boatPose()
    client { mc ->
        val player = checkNotNull(mc.player)
        RotationManager.setRotationTarget(
            RotationTarget(
                rotation = Rotation(player.yRot + 45f, player.xRot),
                ticksUntilReset = 20,
                movementCorrection = MovementCorrection.SILENT,
            ),
            Priority.IMPORTANT_FOR_USAGE_1,
            ModuleSpeed,
        )
    }

    var observedSilentRotation = false
    input.holdKey { it.keyUp }
    try {
        repeat(20) {
            ticks(1)
            if (client { RotationManager.currentRotation != null }) {
                observedSilentRotation = true
            }
        }
    } finally {
        input.releaseKey { it.keyUp }
    }

    check(observedSilentRotation) { "Silent rotation target did not become active" }
    val end = boatPose()
    check(end.x - start.x > 1.0) { "Boat did not advance east during silent rotation: start=$start, end=$end" }
    assertStraightCourse(start, end, "silent rotation active")
}

private fun GameTestScope.boatPose(): BoatPose = client { mc ->
    val boat = checkNotNull(mc.player?.vehicle) { "Player is not riding a boat" }
    BoatPose(boat.x, boat.z, boat.yRot)
}

private fun assertStraightCourse(start: BoatPose, end: BoatPose, label: String) {
    val lateralDrift = abs(end.z - start.z)
    check(lateralDrift < 0.25) { "Boat drifted laterally ($lateralDrift) with $label: start=$start, end=$end" }
    val yawChange = abs(Mth.wrapDegrees(end.yRot - start.yRot))
    check(yawChange < 1.0f) { "Boat yaw changed ($yawChange) with $label: start=$start, end=$end" }
}
