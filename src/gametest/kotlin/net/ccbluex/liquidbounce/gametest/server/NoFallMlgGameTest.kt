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
import net.ccbluex.liquidbounce.features.module.modules.player.nofall.ModuleNoFall
import net.ccbluex.liquidbounce.gametest.carried
import net.ccbluex.liquidbounce.gametest.health
import net.ccbluex.liquidbounce.gametest.harness.configure
import net.ccbluex.liquidbounce.gametest.harness.enable
import net.ccbluex.liquidbounce.gametest.restoring
import net.ccbluex.liquidbounce.utils.entity.fallingPlayer
import net.minecraft.client.Minecraft
import net.minecraft.core.BlockPos
import net.minecraft.world.item.Items
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks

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
    }
}

/** Empties and heals the player, puts the platform back and stands it on the platform again. */
private fun GameTestScope.setUp() {
    // Off the block below the landing first: a landing that was cut short leaves the player standing in it
    teleport(BlockPos(TARGET.x, LANDING + 1, TARGET.z))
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
        trace += "y=${"%.3f".format(player.y)} fd=${"%.2f".format(player.fallDistance)} " +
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
private fun GameTestScope.awaitPlaced(what: String, block: Block, timeout: Int = PLACEMENT_TIMEOUT) {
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
    return "y=${"%.3f".format(player.y)} fd=${"%.2f".format(player.fallDistance)} ground=${player.onGround()} " +
        "sneak=${player.isShiftKeyDown} collision=${collision?.pos} in ${collision?.tick} " +
        "above=${player.y >= TARGET.y} scaffolding=${player.inventory.countItem(Items.SCAFFOLDING)} " +
        "ladder=${player.inventory.countItem(Items.LADDER)}"
}
