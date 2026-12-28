/*
 * This file is part of LiquidBounce (https://github.com/CCBlueX/LiquidBounce)
 *
 * Copyright (c) 2015 - 2026 CCBlueX
 *
 * LiquidBounce is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package net.ccbluex.liquidbounce.features.module.modules.combat.automace

import net.minecraft.client.player.LocalPlayer
import net.minecraft.world.level.ClipContext
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3

private fun ModuleAutoMace.planHighCatch(
    p: LocalPlayer,
    elapsed: Int,
): AutoMaceFlightPlan.JumpShot? {
    if (!canJumpAgain(p) || observedPearl == null) return null
    if (p.onGround()) {
        return highCatch(
            checkNotNull(pearlVelocity),
            elapsed,
            p.getEyePosition().subtract(checkNotNull(pearlEye)),
        )
    }
    val feet: Vec3 = p.position()
    val floor =
        p.level()
            .clip(
                ClipContext(
                    feet,
                    feet.add(0.0, -16.0, 0.0),
                    ClipContext.Block.COLLIDER,
                    ClipContext.Fluid.ANY,
                    p,
                )
            )
    if (floor.getType() != HitResult.Type.BLOCK) return null
    val landing =
        landing(
            p.getEyePosition().subtract(checkNotNull(pearlEye)),
            p.getDeltaMovement(),
            feet.y - floor.getLocation().y,
            elapsed,
        )
    return if (landing == null) {
        null
    } else {
        highCatch(checkNotNull(pearlVelocity), landing.age, landing.eye)
    }
}

internal fun ModuleAutoMace.jumpIntercept(p: LocalPlayer, elapsed: Int, origin: Vec3, velocity: Vec3, age: Int) =
    if (highFlight) {
        verticalEntry(velocity, age, elapsed, origin, movement(p), neuralProjectile)
    } else {
        entryAt(velocity, elapsed, origin, movement(p), age, age, neuralProjectile)
    }

internal fun ModuleAutoMace.planFollowJump(
    p: LocalPlayer,
    elapsed: Int,
    origin: Vec3,
    shot: AutoMaceFlightPlan.Intercept?,
) {
    if (highFlight && followJump == null && elapsed <= 12) {
        val jump = planHighCatch(p, elapsed)
        if (jump != null && (shot == null || jump.shot.error < shot.error)) followJump = jump
    }
    val enemy = target ?: return
    val plan = flight ?: return
    val observed = observedPearl != null || elapsed >= 5
    if (!directPearl || !valid(enemy) || !p.onGround() || elapsed >= plan.tick || !observed) return
    val canHop = canJumpAgain(p)
    if (!canHop || followJump == null) {
        val offset = enemy.position().subtract(checkNotNull(pearlEye))
        followJump =
            quickShot(
                checkNotNull(pearlVelocity),
                offset,
                elapsed,
                origin,
                if (canHop) null else movement(p),
                closeBoost,
            )
    }
}

internal fun ModuleAutoMace.validFollowJump(p: LocalPlayer, jump: AutoMaceFlightPlan.JumpShot) =
    valid(target) && (jump.jumpAt < 0 || canJumpAgain(p))

internal fun ModuleAutoMace.waitForFollowJump(
    p: LocalPlayer,
    elapsed: Int,
    jump: AutoMaceFlightPlan.JumpShot,
): Boolean {
    if (!validFollowJump(p, jump)) return false
    if (elapsed < jump.jumpAt || jump.jumpAt < 0 && elapsed < jump.fireAt) return true
    if (elapsed == jump.jumpAt && p.onGround()) {
        jumpAt = p.tickCount + 1
        return true
    }
    return elapsed < jump.fireAt && p.deltaMovement.y > 0
}
