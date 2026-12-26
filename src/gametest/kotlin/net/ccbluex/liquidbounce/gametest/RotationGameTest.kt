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

import kotlinx.coroutines.launch
import net.ccbluex.agent.simulation.PositionExtrapolation
import net.ccbluex.gametest.harness.GameTestScope
import net.ccbluex.gametest.harness.SingleplayerGameTest
import net.ccbluex.liquidbounce.event.EventListener
import net.ccbluex.liquidbounce.event.eventListenerScope
import net.ccbluex.liquidbounce.event.tickUntil
import net.ccbluex.liquidbounce.gametest.harness.configure
import net.ccbluex.liquidbounce.utils.aiming.RotationManager
import net.ccbluex.liquidbounce.utils.aiming.RotationTarget
import net.ccbluex.liquidbounce.utils.aiming.RotationsValueGroup
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.aiming.features.processors.anglesmooth.impl.InterpolationAngleSmooth
import net.ccbluex.liquidbounce.utils.aiming.projectiles.ProjectileSurface
import net.ccbluex.liquidbounce.utils.aiming.projectiles.SituationalProjectileAngleCalculator
import net.ccbluex.liquidbounce.utils.aiming.projectiles.aimAt
import net.ccbluex.liquidbounce.utils.client.player
import net.ccbluex.liquidbounce.utils.client.world
import net.ccbluex.liquidbounce.utils.entity.rotation
import net.ccbluex.liquidbounce.utils.kotlin.Priority
import net.ccbluex.liquidbounce.utils.render.trajectory.TrajectoryDescriptor
import net.minecraft.world.entity.EntityDimensions
import net.minecraft.world.entity.EntityTypes
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs

private const val RELEASE_TICKS = 200

private object Asker : EventListener

class RotationGameTest : SingleplayerGameTest({
    run("time set noon")
    run("difficulty easy")
    run("gamemode creative $playerName")
    run("tp $playerName 0.5 ${origin.y} 0.5 0 0")

    handsTheViewBack()
    asksUntilTheAnswerIsYes()
    looksUntilTheServerHasTheView(pitch = 60f)
    looksWhileRiding()
    meetsTheSolversOwnAim()
})

private fun GameTestScope.handsTheViewBack() {
    val sensitivity = client { it.options.sensitivity().get() }
    val rotations = RotationsValueGroup(Asker, combatSpecific = true)
    val aims = rotations.angleSmooth
    val slowest = aims.modes.first { it is InterpolationAngleSmooth }
    configure(slowest, "HorizontalSpeed" to 1..1, "VerticalSpeed" to 1..1)
    try {
        client { it.options.sensitivity().set(1.0) }
        for (aim in aims.modes.map { it.name }) {
            val target = client { player.rotation.add(x = 30f, y = 30f) }
            client {
                RotationManager.setRotationTarget(RotationTarget(target.yaw, target.pitch), Priority.NORMAL, Asker)
            }
            ticks(1)
            client {
                aims.setByString(aim)
                RotationManager.setRotationTarget(rotations.toRotationTarget(target), Priority.NORMAL, Asker)
            }
            ticks(2)
            check(client { RotationManager.currentRotation != null }) { "$aim did not turn" }
            awaitClient("$aim to hand the view back", RELEASE_TICKS) { RotationManager.currentRotation == null }
        }
    } finally {
        client { it.options.sensitivity().set(sensitivity) }
    }
}

private fun GameTestScope.asksUntilTheAnswerIsYes() {
    val target = RotationsValueGroup(Asker).toRotationTarget(yaw = 90f)
    var asked = 0
    client { RotationManager.setRotationTarget(target, Priority.NORMAL, Asker) { ++asked == 3 } }
    ticks(target.ticksUntilReset + 2)
    check(client { asked } == 3) { "the request was asked $asked times" }
}

private fun GameTestScope.looksUntilTheServerHasTheView(pitch: Float) {
    val rotations = RotationsValueGroup(Asker)
    val seen = AtomicReference<Rotation>()
    client {
        Asker.eventListenerScope.launch {
            tickUntil { rotations.rotateTo(pitch = pitch, priority = Priority.NORMAL, tolerance = 1f).isMetByServer }
            seen.set(RotationManager.serverRotation)
        }
    }
    awaitClient("the server to have the view") { seen.get() != null }
    check(abs(seen.get().pitch - pitch) <= 1f) { "the wait went on at $seen" }
}

private fun GameTestScope.looksWhileRiding() {
    run("summon horse 0.5 ${origin.y} 0.5 {Tame:1b,Silent:1b,Tags:[\"mount\"]}")
    run("ride $playerName mount @e[tag=mount,limit=1]")
    awaitClient("the player to ride") { player.isPassenger }
    try {
        looksUntilTheServerHasTheView(pitch = -60f)
    } finally {
        run("kill @e[tag=mount]")
        run("tp $playerName 0.5 ${origin.y} 0.5 0 0")
    }
}

private fun GameTestScope.meetsTheSolversOwnAim() {
    run("summon husk 0.5 ${origin.y} 10.5 {NoAI:1b,Silent:1b,PersistenceRequired:1b}")
    awaitClient("the husk") { husk() != null }
    val misses = client {
        val husk = checkNotNull(husk())
        val start = player.position()
        val old = Vec3(player.xo, player.yo, player.zo)
        val isOnGround = player.onGround()
        try {
            missedAims(husk, start)
        } finally {
            player.setPos(start)
            player.setOldPosAndRot(old, player.yRotO, player.xRotO)
            player.setOnGround(isOnGround)
        }
    }
    check(misses.isEmpty()) { "${misses.size} aims miss their own surface:\n${misses.joinToString("\n")}" }
}

private fun missedAims(husk: LivingEntity, start: Vec3): List<String> {
    val projectiles = listOf(
        TrajectoryDescriptor.BOW_ARROW,
        TrajectoryDescriptor.CROSSBOW_ARROW,
        TrajectoryDescriptor.TRIDENT,
        TrajectoryDescriptor.SNOWBALL,
        TrajectoryDescriptor.ENDER_PEARL,
        TrajectoryDescriptor.WIND_CHARGE,
    )
    return projectiles.flatMap { projectile ->
        val reach = if (projectile.trajectoryType.requiresInitialTickCorrection) 14.0 else 28.0
        listOf(3.0, 5.0, 8.0, 14.0, 20.0, 28.0).filter { it <= reach }.flatMap { distance ->
            steps().filterNot { step ->
                moveBy(start, step)
                isAimMet(projectile, husk, start.add(0.0, 0.0, distance))
            }.map { "${projectile.trajectoryType} $distance blocks away, moving $it" }
        }
    }
}

private fun moveBy(start: Vec3, step: Vec3) {
    player.setPos(start.add(0.0, 0.5, 0.0))
    player.setOldPosAndRot(player.position().subtract(step), player.yRotO, player.xRotO)
    player.setOnGround(false)
}

private fun isAimMet(projectile: TrajectoryDescriptor, husk: LivingEntity, position: Vec3): Boolean {
    val (rotation, surface) = projectile.aimAt(husk, PositionExtrapolation.constant(position))
        ?: return projectile == TrajectoryDescriptor.WIND_CHARGE
    if (projectile != TrajectoryDescriptor.ENDER_PEARL) {
        return surface.isHitBy(player.eyePosition, rotation)
    }

    val landing = ProjectileSurface(AABB.ofSize(position, 2.0, 2.0, 2.0), projectile)
    val throwing = SituationalProjectileAngleCalculator.calculateAngleForStaticTarget(
        projectile.trajectoryInfo,
        position,
        EntityDimensions.fixed(1f, 0f),
    )
    return surface.isHitBy(player.eyePosition, rotation) &&
        throwing != null && landing.isHitBy(player.eyePosition, throwing)
}

private fun steps() = listOf(0.0, 0.3, 0.6).flatMap { speed ->
    (0 until 8).flatMap { eighth ->
        val direction = Vec3.directionFromRotation(0f, eighth * 45f).scale(speed)
        listOf(-0.5, 0.0, 0.33).map { direction.add(0.0, it, 0.0) }
    }
}

private fun husk() = world.entitiesForRendering().firstOrNull { it.type == EntityTypes.HUSK } as? LivingEntity
