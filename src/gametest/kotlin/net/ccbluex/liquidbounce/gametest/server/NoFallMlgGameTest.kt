/*
 * This file is part of LiquidBounce (https://github.com/CCBlueX/LiquidBounce)
 *
 * Copyright (c) 2026 CCBlueX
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

package net.ccbluex.liquidbounce.gametest.server

import net.ccbluex.gametest.harness.GameTestScope
import net.ccbluex.gametest.harness.ServerGameTest
import net.ccbluex.gametest.harness.SingleplayerGameTest
import net.ccbluex.gametest.harness.TestWorld
import net.ccbluex.gametest.harness.action.awaitServer
import net.ccbluex.gametest.harness.action.fill
import net.ccbluex.gametest.harness.action.give
import net.ccbluex.gametest.harness.action.setBlock
import net.ccbluex.gametest.harness.action.teleport
import net.ccbluex.liquidbounce.config.types.group.ModeValueGroup
import net.ccbluex.liquidbounce.config.types.group.ValueGroup
import net.ccbluex.liquidbounce.features.module.modules.player.nofall.ModuleNoFall
import net.ccbluex.liquidbounce.gametest.carried
import net.ccbluex.liquidbounce.gametest.health
import net.ccbluex.liquidbounce.gametest.harness.configure
import net.ccbluex.liquidbounce.gametest.harness.disable
import net.ccbluex.liquidbounce.gametest.harness.enable
import net.ccbluex.liquidbounce.gametest.harness.setting
import net.ccbluex.liquidbounce.gametest.restoring
import net.ccbluex.liquidbounce.utils.entity.fallingPlayer
import net.ccbluex.liquidbounce.utils.movement.DirectionalInput
import net.minecraft.client.Minecraft
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.item.Items
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.LadderBlock
import net.minecraft.world.phys.Vec3

// The platform of the void world is a 9 by 9 of stone with its top at y 64
private const val LANDING = 64

// Twelve blocks fall for nine damage, so a fall that is not caught is survived and can be measured
private const val FALL = 12

// Where the MLG places what it catches the fall with: the air block the player's feet end up in
private val TARGET = BlockPos(0, LANDING, 0)

private const val FULL_HEALTH = 20f

// Long enough for the server's damage to reach the client
private const val SETTLE_TICKS = 10

// A fall of twelve blocks is caught within a few ticks of the landing
private const val PLACEMENT_TIMEOUT = 60

// The water is picked up between 200 ms and 1000 ms after it was placed, which a run that ticks faster than 20 per
// second needs several hundred ticks for
private const val PICKUP_TIMEOUT = 400

// The inventory of the client follows the server's answer to `give` a tick or two later
private const val INVENTORY_TICKS = 5

/**
 * [ModuleNoFall] in its MLG mode has to catch every kind of fall the vanilla game throws at a player: a bucket of
 * water that is placed in the air block the player lands in and picked up again afterwards, scaffolding it has to
 * sneak through, a ladder it has to place against a wall, a fall that reaches terminal velocity, and nothing at all
 * where the fall does no damage or is not worth catching. A fall it does not catch has to hurt, or none of the
 * checks above prove anything.
 */
class NoFallMlgGameTest : SingleplayerGameTest(TestWorld.VOID, noFallMlg)

/** The same on the game test server, where the placements and the forced sneak have to pass an anticheat. */
class NoFallMlgServerGameTest : ServerGameTest(TestWorld.VOID, noFallMlg)

private val noFallMlg: GameTestScope.() -> Unit = {
    run("gamemode survival $playerName")
    // Fall damage scales with the difficulty and a peaceful world, which tests start in, takes none of it
    run("difficulty normal")

    context.restoring(ModuleNoFall) {
        configure(ModuleNoFall, "Mode" to "MLG")
        enable(ModuleNoFall)

        // A bucket in the hand: the water has to be there before the player is, and taken back afterwards
        setUp()
        give("minecraft:water_bucket")
        check(carried("minecraft:water_bucket") == 1) { "the player was given no water bucket" }
        ticks(INVENTORY_TICKS)

        fallFrom()
        awaitPlaced("water", Blocks.WATER)
        val first = land()
        check(first.health == FULL_HEALTH) { "the water bucket MLG left ${first.health} of ${first.fall} blocks" }
        awaitClient("the placed water to be picked up", PICKUP_TIMEOUT) { !water(it) }
        check(carried("minecraft:water_bucket") == 1) { "the water bucket did not come back to the player" }
        check(carried("minecraft:bucket") == 0) { "the player was left with an empty bucket" }

        // The bucket that came back is used again, on a fresh fall
        fallFrom()
        awaitPlaced("water", Blocks.WATER)
        val second = land()
        check(second.health == FULL_HEALTH) { "the second fall left ${second.health} of ${second.fall} blocks" }
        awaitClient("the second water to be picked up", PICKUP_TIMEOUT) { !water(it) }

        // The same from the offhand, with nothing in the hand to place it with
        setUp()
        run("item replace entity $playerName weapon.offhand with minecraft:water_bucket")
        check(carried("minecraft:water_bucket", "weapon.offhand") == 1) { "no water bucket went to the offhand" }
        ticks(INVENTORY_TICKS)

        fallFrom()
        awaitPlaced("water", Blocks.WATER)
        val offhand = land()
        check(offhand.health == FULL_HEALTH) { "the offhand MLG left ${offhand.health} of ${offhand.fall} blocks" }
        awaitClient("the offhand water to be picked up", PICKUP_TIMEOUT) { !water(it) }
        check(carried("minecraft:water_bucket", "weapon.offhand") == 1) {
            "the picked up water did not go back into the offhand"
        }

        // The landing may be a block that is not a full stone one: the bucket goes into the air block above it
        waterFallOnto("minecraft:oak_leaves[persistent=true]")
        waterFallOnto("minecraft:stone_slab[type=bottom]")
        waterFallOnto("minecraft:stone_slab[type=top]")

        // Scaffolding is climbed through, so it only catches the fall while the module keeps the player sneaking
        setUp()
        give("minecraft:scaffolding", 16)
        check(carried("minecraft:scaffolding") == 16) { "the player was given no scaffolding" }
        client { checkNotNull(it.player).inventory.selectedSlot = 8 }
        ticks(INVENTORY_TICKS)

        fallFrom()
        awaitPlaced("scaffolding", Blocks.SCAFFOLDING)
        awaitClient("the player to be sneaking through the scaffolding", PLACEMENT_TIMEOUT) {
            checkNotNull(it.player).isShiftKeyDown
        }
        val scaffolded = land()
        check(scaffolded.health == FULL_HEALTH) {
            "the scaffolding left ${scaffolded.health} of ${scaffolded.fall} blocks"
        }
        check(carried("minecraft:scaffolding") == 15) { "no scaffolding was placed" }

        // A ladder goes on the wall next to the fall, and is climbed before the ground is reached
        setUp()
        fill(BlockPos(1, LANDING, -1), BlockPos(1, LANDING + 2, 1), "minecraft:stone")
        awaitServer("block 1 $LANDING 0 minecraft:stone")
        give("minecraft:ladder", 8)
        check(carried("minecraft:ladder") == 8) { "the player was given no ladder" }
        ticks(INVENTORY_TICKS)

        fallFrom()
        awaitPlaced("ladder", Blocks.LADDER)
        val climbed = land()
        check(climbed.health == FULL_HEALTH) { "the ladder left ${climbed.health} of ${climbed.fall} blocks" }
        check(carried("minecraft:ladder") == 7) { "no ladder was placed" }
        movingLadderFall(diagonal = false)
        movingLadderFall(diagonal = true)
        fastLadderFall(height = 20, health = FULL_HEALTH, needsSupport = true)
        for (wall in Direction.Plane.HORIZONTAL) {
            directionalLadderFall(wall)
        }
        interruptLadderFall()
        if (client { it.singleplayerServer != null }) removedLadderFall()
        ladderFalls()
        heldLadderFall()
        interactableLadderFall()
        chargeLadderFall()
        heldSupportLadderFall()
        slowSupportLadderFall()
        jumpLadderFall()
        jumpHayFall()
        jumpWaterFall()
        ladderDisabledFall()
        ladderTiming()

        // The control: with nothing to catch it, the same fall hurts
        setUp()
        fallFrom()
        val unguarded = land()
        check(unguarded.health < FULL_HEALTH) {
            "the unguarded fall of ${unguarded.fall} blocks cost nothing, so the checks above prove nothing"
        }
        check(client { checkNotNull(it.level).getBlockState(TARGET).isAir }) {
            "the MLG placed a block where it had no item for one"
        }

        // A fall short of MinFallDistance is left alone
        setUp()
        check(!hasWater()) { "water stood at $TARGET right after the platform was put back" }
        give("minecraft:water_bucket")
        ticks(INVENTORY_TICKS)
        check(!hasWater()) { "the MLG placed water while the player stood still" }

        fallFrom(height = 4)
        val short = land()
        val planted = client { checkNotNull(it.level).getBlockState(TARGET) }
        check(planted.isAir) {
            "the MLG planted ${planted.block} at $TARGET for a fall of ${short.fall} blocks, " +
                "below its MinFallDistance; the player has ${short.health} left\n" +
                short.trace.joinToString("\n")
        }
        check(carried("minecraft:water_bucket") == 1) { "a bucket was used up below MinFallDistance" }

        // A slime block below takes the damage of every landing, so there is nothing to catch
        setUp()
        setBlock(BlockPos(0, LANDING - 1, 0), "minecraft:slime_block")
        awaitServer("block 0 ${LANDING - 1} 0 minecraft:slime_block")
        give("minecraft:water_bucket")
        ticks(INVENTORY_TICKS)

        fallFrom()
        val slime = land()
        check(slime.health == FULL_HEALTH) { "the slime landing cost ${FULL_HEALTH - slime.health} health" }
        ticks(SETTLE_TICKS)
        check(client { checkNotNull(it.level).getBlockState(TARGET).isAir }) {
            "the MLG placed water on a landing that takes no fall damage"
        }
        check(carried("minecraft:water_bucket") == 1) { "the bucket was used up for nothing" }

        // A fall from forty blocks reaches terminal velocity on the way and costs more health than a player has, so
        // this one is played with forty of it
        setUp()
        run("attribute $playerName minecraft:max_health base set 40")
        run("effect give $playerName minecraft:instant_health 10 10")
        give("minecraft:water_bucket")
        ticks(INVENTORY_TICKS)

        fallFrom(height = 40)
        awaitPlaced("water", Blocks.WATER)
        val fast = land()
        check(fast.health == 40f) { "the fall from forty blocks left ${fast.health} of 40" }
        fastLadderFall(height = 40, health = 40f, needsSupport = false)
    }
}

private fun GameTestScope.movingLadderFall(diagonal: Boolean) {
    setUp()
    setBlock(TARGET.east(), "minecraft:stone")
    give("minecraft:ladder", 8)
    ticks(INVENTORY_TICKS)
    val start = if (diagonal) "0.14 ${LANDING + FALL} 0.04 -45" else "-0.05 ${LANDING + FALL} 0.5 -90"
    run("tp $playerName $start 0")
    awaitClient("airborne before steering") { it.player?.onGround() == false }
    input.holdKey { it.keyUp }
    try {
        ticks(4)
    } finally {
        input.releaseKey { it.keyUp }
    }
    ticks(1)
    val velocity = client { checkNotNull(it.player).deltaMovement }
    check(velocity.x > 0.03 && (!diagonal || velocity.z > 0.03)) { "No momentum after release: $velocity" }
    checkLadderLanding(TARGET, Direction.WEST, FULL_HEALTH)
}

private fun GameTestScope.fastLadderFall(height: Int, health: Float, needsSupport: Boolean) {
    setUp()
    if (needsSupport) {
        give("minecraft:stone", 8)
    } else {
        setBlock(TARGET.east(), "minecraft:stone")
    }
    give("minecraft:ladder", 8)
    ticks(INVENTORY_TICKS)
    fallFrom(height)
    val speed = if (needsSupport) 1.3 else 1.8
    awaitClient("descending faster than $speed blocks per tick", PLACEMENT_TIMEOUT) {
        checkNotNull(it.player).deltaMovement.y < -speed
    }
    if (!needsSupport) {
        checkLadderLanding(TARGET, Direction.WEST, health)
        return
    }

    // A terminal-speed fall is what a two-stage placement cannot afford; it must then spend neither block
    val caught = land()
    val stone = carried("minecraft:stone")
    val ladder = carried("minecraft:ladder")
    val completed = stone == 7 && ladder == 7 && caught.health >= 19f
    val refused = stone == 8 && ladder == 8 && caught.health < health
    check(completed || refused) {
        "The two-stage plan was left half done from $height blocks: ${caught.health} health, " +
            "$stone stone, $ladder ladder\n" + caught.trace.joinToString("\n")
    }
}

private fun GameTestScope.directionalLadderFall(wall: Direction) {
    setUp()
    val target = BlockPos(-2, LANDING, -2)
    setBlock(target.relative(wall), "minecraft:stone")
    give("minecraft:ladder", 8)
    ticks(INVENTORY_TICKS)
    val start = Vec3.atBottomCenterOf(target).relative(wall, 0.14)
    run("tp $playerName ${start.x} ${LANDING + FALL} ${start.z} 0 0")
    awaitClient("falling beside $wall") { it.player?.onGround() == false }
    checkLadderLanding(target, wall.opposite, FULL_HEALTH)
}

private fun GameTestScope.checkLadderLanding(pos: BlockPos, facing: Direction?, health: Float) {
    val result = land()
    val state = client { checkNotNull(it.level).getBlockState(pos) }
    val feet = client { checkNotNull(it.player).position() }
    check(result.health == health && feet.y == pos.y.toDouble() && state.block === Blocks.LADDER &&
        (facing == null || state.getValue(LadderBlock.FACING) == facing)) {
        "Expected $facing at $pos, got $state, feet=$feet, health=${result.health}\n${result.trace.joinToString("\n")}"
    }
    val remaining = carried("minecraft:ladder")
    check(remaining == 7) { "Expected one ladder consumed at $pos facing $facing, $remaining of 8 left" }
    check(client { !DirectionalInput(checkNotNull(it.player).input).isMoving }) { "Still steering after landing" }
}

private fun GameTestScope.interruptLadderFall() {
    setUp()
    setBlock(TARGET.east(), "minecraft:stone")
    give("minecraft:ladder", 8)
    ticks(INVENTORY_TICKS)
    run("tp $playerName 0.64 ${LANDING + FALL} 0.5 0 0")
    awaitClient("automatic correction before interruption", PLACEMENT_TIMEOUT) {
        val player = checkNotNull(it.player)
        !player.onGround() && DirectionalInput(player.input).isMoving
    }
    disable(ModuleNoFall)
    try {
        ticks(1)
        check(client { !DirectionalInput(checkNotNull(it.player).input).isMoving }) { "Still steering after disable" }
        land()
    } finally {
        enable(ModuleNoFall)
    }
}

private fun GameTestScope.removedLadderFall() {
    setUp()
    setBlock(TARGET.east(), "minecraft:stone")
    give("minecraft:ladder")
    val gravity = "attribute $playerName minecraft:gravity modifier"
    run("$gravity add liquidbounce:ladder_test -0.75 add_multiplied_total")
    try {
        ticks(INVENTORY_TICKS)
        run("tp $playerName 0.64 ${LANDING + FALL} 0.5 0 0")
        awaitClient("steering before the target disappears", PLACEMENT_TIMEOUT) {
            val player = checkNotNull(it.player)
            player.fallDistance > 5 && DirectionalInput(player.input).isMoving
        }
        setBlock(TARGET, "minecraft:ladder[facing=west]")
        run("clear $playerName minecraft:ladder")
        awaitClient("ladder present with no replacement") {
            checkNotNull(it.level).getBlockState(TARGET).block === Blocks.LADDER &&
                checkNotNull(it.player).inventory.countItem(Items.LADDER) == 0
        }
        ticks(1)
        val removal = run("execute if block 0 $LANDING 0 minecraft:ladder run setblock 0 $LANDING 0 minecraft:air")
        check(server.result(removal) == 1) { "Server did not remove the ladder" }
        input.holdKey { it.keyLeft }
        try {
            awaitClient("ladder removal") { checkNotNull(it.level).getBlockState(TARGET).isAir }
            ticks(1)
            client {
                val player = checkNotNull(it.player)
                check(!player.onGround() && player.fallDistance > 5) { "Removal was too late: ${describeFall(it)}" }
                check(DirectionalInput(player.input) == DirectionalInput.LEFT) { "Still steering after ladder removal" }
            }
        } finally {
            input.releaseKey { it.keyLeft }
        }
    } finally {
        run("$gravity remove liquidbounce:ladder_test")
    }
    check(land().health < FULL_HEALTH) { "The removed ladder still caught the fall" }
}

private fun GameTestScope.ladderTiming() {
    val ladder = mlgGroup("Ladder")
    val rotations = mlgGroup("Rotations")
    // The turn speeds below are the settings of this mode, so it must not depend on which one is active by default
    configure(rotations, "AngleSmooth" to "Linear")
    val linear = (rotations.setting<Any>("AngleSmooth") as ModeValueGroup<*>).activeMode
    configure(ladder, "AdjustMovement" to false)
    configure(linear, "HorizontalTurnSpeed" to (5f..5f))

    fun wallFall(secondWall: Boolean): Landing {
        setUp()
        setBlock(TARGET.east(), "minecraft:stone")
        if (secondWall) setBlock(TARGET.north(), "minecraft:stone")
        give("minecraft:ladder", 8)
        ticks(INVENTORY_TICKS)
        run("tp $playerName 0.5 ${LANDING + FALL} 0.66 -107.74 80")
        awaitClient("falling beside a wall") { it.player?.onGround() == false }
        return land()
    }

    val single = wallFall(false)
    val corner = wallFall(true)
    val cornerLadders = carried("minecraft:ladder")
    setUp()
    configure(linear, "HorizontalTurnSpeed" to (1f..1f))
    give("minecraft:stone", 8)
    give("minecraft:ladder", 8)
    ticks(INVENTORY_TICKS)
    run("tp $playerName 0.32 ${LANDING + FALL} 0.7 -171.47 73")
    awaitClient("falling with a limited turn speed") { it.player?.onGround() == false }
    val slow = land()
    val stones = carried("minecraft:stone")
    val ladders = carried("minecraft:ladder")
    configure(linear, "HorizontalTurnSpeed" to (180f..180f))

    // The same fall with a turn speed that suffices, so the plan above was skipped for the lack of time and not
    // because nothing else ruled it out
    setUp()
    give("minecraft:stone", 8)
    give("minecraft:ladder", 8)
    ticks(INVENTORY_TICKS)
    run("tp $playerName 0.32 ${LANDING + FALL} 0.7 -171.47 73")
    awaitClient("falling with a turn speed that suffices") { it.player?.onGround() == false }
    val fast = land()
    val fastStones = carried("minecraft:stone")
    val fastLadders = carried("minecraft:ladder")
    configure(ladder, "AdjustMovement" to true)
    check(single.health == FULL_HEALTH && corner.health == FULL_HEALTH && cornerLadders == 7) {
        "single=${single.health}, corner=${corner.health} ($cornerLadders ladders)\n${corner.trace}"
    }
    check(stones == 8 && ladders == 8) {
        "The two-click plan was started with a turn speed that cannot finish it: " +
            "$stones stones, $ladders ladders\n${slow.trace}"
    }
    check(
        (fastStones == 7 && fastLadders == 7 && fast.health >= 19f) ||
            (fastStones == 8 && fastLadders == 8 && fast.health < FULL_HEALTH),
    ) {
        "The two-stage plan was left half done with a turn speed that suffices: ${fast.health}, " +
            "$fastStones stones, $fastLadders ladders\n${fast.trace}"
    }

    setUp()
    configure(ladder, "PlaceSupport" to false)
    give("minecraft:stone", 8)
    give("minecraft:ladder", 8)
    give("minecraft:hay_block", 8)
    ticks(INVENTORY_TICKS)
    fallFrom()
    awaitPlaced("hay instead of unsupported ladder", Blocks.HAY_BLOCK)
    val fallback = land()
    check(fallback.health > slow.health) { "Hay did not reduce damage: ${fallback.trace}" }
    check(carried("minecraft:stone") == 8 && carried("minecraft:ladder") == 8 && carried("minecraft:hay_block") == 7)
    configure(ladder, "PlaceSupport" to true)
}

private fun GameTestScope.ladderFalls() {
    setUp()
    fill(BlockPos(1, LANDING, -1), BlockPos(1, LANDING + 2, 1), "minecraft:stone")
    give("minecraft:ladder", 8)
    ticks(INVENTORY_TICKS)
    run("tp $playerName 0.64 ${LANDING + FALL} 0.5")
    awaitClient("falling close to the east wall") { it.player?.onGround() == false }
    awaitPlaced("off-center ladder", Blocks.LADDER)
    val corrected = land()
    check(corrected.health == FULL_HEALTH && client { checkNotNull(it.player).y == LANDING.toDouble() }) {
        "Missed the ladder or landed on its top: ${corrected.trace}"
    }
    check(carried("minecraft:ladder") == 7)

    setUp()
    give("minecraft:ladder", 8)
    give("minecraft:stone", 8)
    ticks(INVENTORY_TICKS)
    fallFrom()
    val supported = land()
    val supportStone = carried("minecraft:stone")
    val supportLadder = carried("minecraft:ladder")
    // Support and ladder need three ticks between them, which a faster fall cannot afford: all of the plan or none
    val completed = supportStone == 7 && supportLadder == 7 && supported.health >= 19f
    val refused = supportStone == 8 && supportLadder == 8 && supported.health < FULL_HEALTH
    check(completed || refused) {
        "The two-stage plan was left half done: ${supported.health} health, " +
            "$supportStone stone, $supportLadder ladder\n" + supported.trace.joinToString("\n")
    }

    setUp()
    give("minecraft:ladder", 8)
    give("minecraft:stone", 8)
    give("minecraft:water_bucket")
    client { checkNotNull(it.player).inventory.selectedSlot = 0 }
    ticks(INVENTORY_TICKS)
    fallFrom()
    awaitPlaced("water before ladder", Blocks.WATER)
    check(land().health == FULL_HEALTH)
    check(carried("minecraft:stone") == 8 && carried("minecraft:ladder") == 8)
    awaitClient("water pickup after mixed inventory fall", PICKUP_TIMEOUT) { !water(it) }

    // A ladder wins over the hay block it would fall back to, so the fall is caught instead of softened
    setUp()
    setBlock(TARGET.east(), "minecraft:stone")
    give("minecraft:ladder", 8)
    give("minecraft:hay_block", 8)
    ticks(INVENTORY_TICKS)
    fallFrom()
    awaitPlaced("ladder over the hay block", Blocks.LADDER)
    checkLadderLanding(TARGET, Direction.WEST, FULL_HEALTH)
    check(carried("minecraft:hay_block") == 8) { "The hay block was used although a ladder fit" }

    // A cobweb is a single placement and goes before the ladder, which has to be turned to and steered into
    setUp()
    setBlock(TARGET.east(), "minecraft:stone")
    give("minecraft:ladder", 8)
    give("minecraft:cobweb", 8)
    ticks(INVENTORY_TICKS)
    fallFrom()
    awaitPlaced("cobweb instead of a ladder", Blocks.COBWEB)
    val webbed = land()
    check(webbed.health == FULL_HEALTH) { "The cobweb left ${webbed.health} of ${webbed.fall} blocks: ${webbed.trace}" }
    check(carried("minecraft:ladder") == 8) { "A ladder was used although a cobweb was in the inventory" }
}

/**
 * A fall that keeps the key that made the momentum held. A player who runs off a ledge keeps running, so the module
 * has to override a live key and still catch a fall that drifts sideways at walking pace.
 */
private fun GameTestScope.heldLadderFall() {
    setUp()
    fill(BlockPos(1, LANDING, -1), BlockPos(1, LANDING + 2, 1), "minecraft:stone")
    give("minecraft:ladder", 8)
    ticks(INVENTORY_TICKS)
    run("tp $playerName 0.3 ${LANDING + FALL} -1.5 0 0")
    awaitClient("airborne before running along the wall") { it.player?.onGround() == false }
    input.holdKey { it.keyUp }
    try {
        awaitClient("running speed along the wall", PLACEMENT_TIMEOUT) {
            checkNotNull(it.player).deltaMovement.z > 0.08
        }
        awaitPlaced("ladder on the wall the player runs along", Blocks.LADDER)
    } finally {
        input.releaseKey { it.keyUp }
    }
    val velocity = client { checkNotNull(it.player).deltaMovement }
    check(velocity.z > 0.08) { "The held key left no momentum when the ladder went in: $velocity" }
    checkLadderLanding(TARGET, Direction.WEST, FULL_HEALTH)
}

/**
 * A wall that opens a screen when it is clicked has to be sneaked on, or the click opens the screen instead of
 * placing the ladder.
 */
private fun GameTestScope.interactableLadderFall() {
    setUp()
    setBlock(TARGET.east(), "minecraft:crafting_table")
    give("minecraft:ladder", 8)
    ticks(INVENTORY_TICKS)
    fallFrom()
    awaitPlaced("ladder on the crafting table", Blocks.LADDER)
    val caught = land()
    check(caught.health == FULL_HEALTH && carried("minecraft:ladder") == 7) {
        "The ladder was not placed on the crafting table: ${caught.health} health, " +
            "${carried("minecraft:ladder")} ladder\n" + caught.trace.joinToString("\n")
    }
}

/**
 * A fall that moves into a wall rising above it, which is what running off a ledge next to a wall looks like: the
 * player keeps running into the wall while falling down beside it. Steering a player that keeps running moves the
 * block it enters along the wall, so the ladder is expected where the player ends up, not in a fixed one.
 */
private fun GameTestScope.chargeLadderFall() {
    setUp()
    fill(BlockPos(1, LANDING, -1), BlockPos(1, LANDING + 17, 1), "minecraft:stone")
    give("minecraft:ladder", 8)
    ticks(INVENTORY_TICKS)
    run("tp $playerName -0.6 ${LANDING + 16} 0.5 -90 0")
    awaitClient("airborne before running into the wall") { it.player?.onGround() == false }
    input.holdKey { it.keyUp }
    try {
        awaitClient("running into the wall", PLACEMENT_TIMEOUT) {
            checkNotNull(it.player).deltaMovement.x > 0.08
        }
        awaitClient("the ladder", PLACEMENT_TIMEOUT) {
            checkNotNull(it.player).inventory.countItem(Items.LADDER) == 7
        }
    } finally {
        input.releaseKey { it.keyUp }
    }
    val caught = land()
    val feet = client { checkNotNull(it.player).blockPosition() }
    val ladder = client { checkNotNull(it.level).getBlockState(feet) }
    check(caught.health == FULL_HEALTH && carried("minecraft:ladder") == 7 &&
        ladder.block === Blocks.LADDER && ladder.getValue(LadderBlock.FACING) == Direction.WEST) {
        "The fall into the wall was not caught with a west ladder at $feet: $ladder, " +
            "${caught.health} health\n" + caught.trace.joinToString("\n")
    }
}

/**
 * The two-click plan for a fall that keeps the key held: the player runs off over the platform, and the support
 * block with the ladder have to be up at the block the player still drifts into.
 */
private fun GameTestScope.heldSupportLadderFall() = supportFallBehindPlatform()

/**
 * The same fall with a turn that is too slow for the second click: the support block and the ladder are two clicks,
 * so both have to fit into the ticks the fall leaves or neither is spent.
 */
private fun GameTestScope.slowSupportLadderFall() {
    val rotations = mlgGroup("Rotations")
    configure(rotations, "AngleSmooth" to "Linear")
    val linear = (rotations.setting<Any>("AngleSmooth") as ModeValueGroup<*>).activeMode
    configure(linear, "HorizontalTurnSpeed" to (5f..5f))
    try {
        supportFallBehindPlatform()
    } finally {
        configure(linear, "HorizontalTurnSpeed" to (180f..180f))
    }
}

private fun GameTestScope.supportFallBehindPlatform() {
    setUp()
    give("minecraft:stone", 8)
    give("minecraft:ladder", 8)
    ticks(INVENTORY_TICKS)
    run("tp $playerName 0.4 ${LANDING + FALL} -1.5 0 0")
    awaitClient("airborne before running over the platform") { it.player?.onGround() == false }
    input.holdKey { it.keyUp }
    try {
        awaitClient("running speed over the platform", PLACEMENT_TIMEOUT) {
            checkNotNull(it.player).deltaMovement.z > 0.05
        }
    } finally {
        input.releaseKey { it.keyUp }
    }
    val caught = land()
    val stone = carried("minecraft:stone")
    val ladder = carried("minecraft:ladder")
    // The support click has to be in reach two ticks before the entry, which a fall with momentum leaves only
    // where the geometry is kind: either the plan completes, or neither block is spent on it
    val completed = stone == 7 && ladder == 7 && caught.health >= 19f
    val refused = stone == 8 && ladder == 8 && caught.health < FULL_HEALTH
    check(completed || refused) {
        "The two-stage plan was left half done behind the platform: ${caught.health} health, " +
            "$stone stone, $ladder ladder\n" + caught.trace.joinToString("\n")
    }
}

/**
 * Runs the jump off the ledge ten blocks above flat ground once per direction, with the keys held from before the
 * run-up to the landing: the momentum of a jump is what a placement cannot keep up with.
 */
private fun GameTestScope.jumpInEveryDirection(
    prepare: GameTestScope.() -> Unit,
    verify: GameTestScope.(yaw: Int, caught: Landing) -> Unit,
) {
    val ledge = LANDING + 10
    setUp()
    fill(BlockPos(-12, LANDING - 1, -12), BlockPos(12, LANDING - 1, 12), "minecraft:stone")
    fill(BlockPos(-2, ledge, -2), BlockPos(2, ledge, 2), "minecraft:stone")
    awaitServer("block 0 $ledge 0 minecraft:stone")
    try {
        for (yaw in 0 until 360 step 45) {
            run("fill -12 $LANDING -12 12 ${ledge - 1} 12 minecraft:air")
            // A placement of the previous jump can end up on the ledge itself and block the next run-up
            run("fill -12 ${ledge + 1} -12 12 ${ledge + 4} 12 minecraft:air")
            setUp()
            prepare()
            ticks(INVENTORY_TICKS)
            val radians = Math.toRadians(yaw.toDouble())
            val start = Vec3(0.5, (ledge + 1).toDouble(), 0.5)
                .subtract(-Math.sin(radians), 0.0, Math.cos(radians))
            run("tp $playerName ${start.x} ${start.y} ${start.z} $yaw 0")
            awaitClient("standing on the ledge") {
                val onLedge = checkNotNull(it.player)
                onLedge.onGround() && onLedge.y >= ledge
            }
            input.holdKey { it.keyUp }
            input.holdKey { it.keySprint }
            input.holdKey { it.keyJump }
            try {
                awaitClient("running on the ledge at $yaw", PLACEMENT_TIMEOUT) {
                    checkNotNull(it.player).deltaMovement.horizontalDistance() > 0.2
                }
                // Hopping on the spot would keep the player on the ledge; the run-up is what the fall starts with
                input.releaseKey { it.keyJump }
                var waited = 0
                while (waited++ < PLACEMENT_TIMEOUT && client { checkNotNull(it.player).y >= ledge }) {
                    ticks(1)
                }
                val left = client { checkNotNull(it.player) }
                check(left.position().y < ledge) {
                    "The player stayed on the ledge at yaw $yaw: pos=${left.position()} " +
                        "onGround=${left.onGround()} input=${DirectionalInput(left.input)}"
                }
                val speed = client { checkNotNull(it.player).deltaMovement.horizontalDistance() }
                check(speed > 0.16) { "The player jumped off at yaw $yaw with only $speed blocks per tick" }
                verify(yaw, land())
            } finally {
                input.releaseKey { it.keyUp }
                input.releaseKey { it.keySprint }
                input.releaseKey { it.keyJump }
            }
        }
    } finally {
        run("fill -12 $LANDING -12 12 ${ledge + 2} 12 minecraft:air")
    }
}

/**
 * Support and ladder take three ticks between them — the click, its block, the next click — and the reach of a
 * player falling this fast hands out two, so the two-stage plan only starts where the jump leaves enough of both:
 * what it must never do is spend the stone without getting the ladder in.
 */
private fun GameTestScope.jumpLadderFall() = jumpInEveryDirection(
    prepare = {
        give("minecraft:stone", 8)
        give("minecraft:ladder", 8)
    },
) { yaw, caught ->
    val stone = carried("minecraft:stone")
    val ladder = carried("minecraft:ladder")
    // A ladder that is in when the player enters takes the fall; one that arrives a tick late leaves a scratch
    val completed = stone == 7 && ladder == 7 && caught.health >= 19f
    val refused = stone == 8 && ladder == 8 && caught.health < FULL_HEALTH
    check(completed || refused) {
        "The two-stage plan was left half done at yaw $yaw: ${caught.health} health, " +
            "$stone stone, $ladder ladder\n" + caught.trace.joinToString("\n")
    }
}

/** A hay block is one click, and one click is what the fall has time for. */
private fun GameTestScope.jumpHayFall() = jumpInEveryDirection(
    prepare = {
        give("minecraft:ladder", 8)
        give("minecraft:hay_block", 8)
    },
) { yaw, caught ->
    check(carried("minecraft:hay_block") == 7 && carried("minecraft:ladder") == 8 && caught.health > 15f) {
        "The hay block was not used at yaw $yaw: ${caught.health} health, " +
            "${carried("minecraft:hay_block")} hay, ${carried("minecraft:ladder")} ladder\n" +
            caught.trace.joinToString("\n")
    }
}

/** A water bucket is one click as well, and the only one that takes the whole fall. */
private fun GameTestScope.jumpWaterFall() = jumpInEveryDirection(
    prepare = {
        give("minecraft:ladder", 8)
        give("minecraft:water_bucket")
    },
) { yaw, caught ->
    check(caught.health == FULL_HEALTH) {
        "The water bucket was not used at yaw $yaw: ${caught.health} health, " +
            "${carried("minecraft:ladder")} ladder\n" + caught.trace.joinToString("\n")
    }
}

/** With the `Ladder` group off, a ladder in the inventory is not used to catch the fall any more. */
private fun GameTestScope.ladderDisabledFall() {
    configure(mlgGroup("Ladder"), "Enabled" to false)
    try {
        setUp()
        setBlock(TARGET.east(), "minecraft:stone")
        give("minecraft:ladder", 8)
        ticks(INVENTORY_TICKS)
        fallFrom()
        val fall = land()
        check(fall.health < FULL_HEALTH && carried("minecraft:ladder") == 8) {
            "The ladder caught the fall with the Ladder group off: ${fall.trace}"
        }
    } finally {
        configure(mlgGroup("Ladder"), "Enabled" to true)
    }
}

/** A settings group of the active MLG mode. */
private fun mlgGroup(name: String): ValueGroup =
    (ModuleNoFall.setting<Any>("Mode") as ModeValueGroup<*>).activeMode.setting<Any>(name) as ValueGroup

/** Empties and heals the player, puts the platform back and stands it on the platform again. */
private fun GameTestScope.setUp() {
    // Off the block below the landing first: a landing that was cut short leaves the player standing in it
    teleport(BlockPos(TARGET.x, LANDING + 1, TARGET.z))
    run("fill -8 $LANDING -8 8 $LANDING 8 minecraft:air replace minecraft:ladder")
    fill(BlockPos(-8, LANDING, -8), BlockPos(8, LANDING + 2, 8), "minecraft:air")
    setBlock(BlockPos(0, LANDING - 1, 0), "minecraft:stone")
    awaitServer("block 0 $LANDING 0 minecraft:air")
    run("clear $playerName")
    run("effect give $playerName minecraft:instant_health 10 10")
    travel(TARGET)
    ticks(1)
}

/** Cuts a fall with the water bucket the player carries, onto a landing of [block]. */
private fun GameTestScope.waterFallOnto(block: String) {
    setUp()
    setBlock(BlockPos(0, LANDING - 1, 0), block)
    awaitServer("block 0 ${LANDING - 1} 0 $block")
    give("minecraft:water_bucket")
    ticks(INVENTORY_TICKS)

    fallFrom()
    awaitPlaced("water", Blocks.WATER)
    val landing = land()
    check(landing.health == FULL_HEALTH) {
        "the water bucket left ${landing.health} of ${landing.fall} blocks on $block"
    }
    awaitClient("the water above $block to be picked up", PICKUP_TIMEOUT) { !water(it) }
    check(carried("minecraft:water_bucket") == 1) { "the bucket did not come back from $block" }
}

/** Teleports the player [height] blocks above the platform and waits for the fall to have started. */
private fun GameTestScope.fallFrom(height: Int = FALL) {
    teleport(BlockPos(TARGET.x, LANDING + height, TARGET.z))
    // The client keeps the ground it stood on until the teleport reaches it
    awaitClient("the player to be falling from $height blocks") { it.player?.onGround() == false }
}

/**
 * The health the player has left after a landing, the fall it took to get there and what the way looked like, which
 * a failure needs to say.
 */
private class Landing(val health: Float, val fall: Double, val trace: List<String>)

/** Waits for the landing and reports the lowest health the player shows on the way and just after it. */
private fun GameTestScope.land(): Landing {
    var lowest = Float.MAX_VALUE
    var fall = 0.0
    val trace = ArrayList<String>()
    awaitClient("the landing") { client ->
        val player = checkNotNull(client.player)
        lowest = minOf(lowest, player.health)
        fall = maxOf(fall, player.fallDistance)
        trace += "pos=${player.position()} velocity=${player.deltaMovement} input=${DirectionalInput(player.input)} " +
            "fd=${"%.2f".format(player.fallDistance)} " +
            "ground=${player.onGround()} water=${player.inventory.countItem(Items.WATER_BUCKET)} " +
            "at=${client.level?.getBlockState(TARGET)?.block}"
        player.onGround()
    }
    repeat(SETTLE_TICKS) {
        ticks(1)
        lowest = minOf(lowest, client { checkNotNull(it.player).health })
    }
    return Landing(minOf(lowest, health()), fall, trace)
}

private fun GameTestScope.water(client: Minecraft) =
    client.level?.getBlockState(TARGET)?.block == Blocks.WATER

/** Whether the server has water at [TARGET], where the client may hold a prediction only. */
private fun GameTestScope.hasWater(): Boolean {
    val id = run("execute if block ${TARGET.x} ${TARGET.y} ${TARGET.z} minecraft:water")
    repeat(GameTestScope.DEFAULT_TIMEOUT) {
        server.result(id)?.let { return it > 0 }
        ticks(1)
    }
    throw AssertionError("The server never answered whether $TARGET is water, see ${server.log}")
}

/**
 * Waits for [block] at [TARGET], and on a failure tells what the fall looked like tick by tick: the module decides
 * from exactly these numbers, and a block that was never placed is only explainable with them.
 */
private fun GameTestScope.awaitPlaced(
    what: String,
    block: Block,
    timeout: Int = PLACEMENT_TIMEOUT,
) {
    val trace = ArrayList<String>(timeout)
    for (tick in 1..timeout) {
        if (client { it.level?.getBlockState(TARGET)?.block == block }) {
            return
        }
        trace += "$tick ${client(::describeFall)}"
        ticks(1)
    }
    throw AssertionError("no $what at $TARGET within $timeout ticks:\n" + trace.joinToString("\n"))
}

private fun describeFall(client: Minecraft): String {
    val player = client.player ?: return "no player"
    val collision = player.fallingPlayer(player.yRot).findCollision(20)
    return "pos=${player.position()} fd=${"%.2f".format(player.fallDistance)} " +
        "ground=${player.onGround()} sneak=${player.isShiftKeyDown} " +
        "collision=${collision?.pos} in ${collision?.tick} " +
        "above=${player.y >= TARGET.y} scaffolding=${player.inventory.countItem(Items.SCAFFOLDING)} " +
        "ladder=${player.inventory.countItem(Items.LADDER)}"
}
