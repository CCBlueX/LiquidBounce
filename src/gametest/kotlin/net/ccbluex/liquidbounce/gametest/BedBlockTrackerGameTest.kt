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

import net.ccbluex.gametest.harness.SingleplayerGameTest
import net.ccbluex.gametest.harness.action.setBlock
import net.ccbluex.liquidbounce.event.EventListener
import net.ccbluex.liquidbounce.event.events.BedStateChangeEvent
import net.ccbluex.liquidbounce.utils.block.bed.BedBlockTracker
import net.ccbluex.liquidbounce.utils.block.isBed
import net.ccbluex.liquidbounce.utils.client.mc
import net.minecraft.core.BlockPos
import net.minecraft.world.level.block.Blocks
import java.util.concurrent.atomic.AtomicBoolean

class BedBlockTrackerGameTest : SingleplayerGameTest({
    val head = BlockPos(origin.x or 15, origin.y, origin.z + 4)
    val cover = head.east()
    setBlock(head.west(), "minecraft:red_bed[part=foot,facing=east]")
    setBlock(head, "minecraft:red_bed[part=head,facing=east]")
    awaitClient("bed at chunk edge") { it.level?.getBlockState(head)?.isBed == true }

    val subscriber = object : BedBlockTracker.Subscriber {
        override val maxLayers = 1
    }
    val listener = object : EventListener {}
    val offThread = AtomicBoolean()
    listener.on(BedStateChangeEvent::class.java) {
        if (!mc.isSameThread) {
            offThread.set(true)
        }
    }.use {
        client { BedBlockTracker.subscribe(subscriber) }
        try {
            awaitClient("existing bed on subscription") { BedBlockTracker.allPositions().contains(head) }
            setBlock(cover, "minecraft:glass")
            awaitClient("bed cover in the neighbouring chunk") {
                BedBlockTracker.iterate().any { (pos, bed) ->
                    pos == head && bed.surroundingBlocks.any { it.block == Blocks.GLASS }
                }
            }
            run("fill ${cover.x} ${cover.y} ${cover.z} ${cover.x} ${cover.y + 1} ${cover.z} minecraft:stone")
            awaitClient("section update replacing glass") {
                BedBlockTracker.iterate().any { (pos, bed) ->
                    pos == head && bed.surroundingBlocks.any { it.block == Blocks.STONE } &&
                        bed.surroundingBlocks.none { it.block == Blocks.GLASS }
                }
            }
            setBlock(head, "minecraft:air")
            awaitClient("bed removal") { !BedBlockTracker.allPositions().contains(head) }
            check(!offThread.get()) { "Bed state published outside the client thread" }
        } finally {
            client { BedBlockTracker.unsubscribe(subscriber) }
        }
    }
})
