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
package net.ccbluex.liquidbounce.gametest.server

import java.util.EnumSet
import net.ccbluex.gametest.harness.SingleplayerGameTest
import net.ccbluex.gametest.harness.TestWorld
import net.ccbluex.liquidbounce.features.module.modules.combat.automace.ModuleAutoMace
import net.ccbluex.liquidbounce.features.module.modules.combat.automace.updateGlideRotation
import net.ccbluex.liquidbounce.gametest.carried
import net.ccbluex.liquidbounce.gametest.harness.configure
import net.ccbluex.liquidbounce.gametest.harness.enable
import net.ccbluex.liquidbounce.gametest.restoring
import net.ccbluex.liquidbounce.utils.aiming.RotationManager
import net.ccbluex.liquidbounce.utils.inventory.InventoryManager
import net.ccbluex.liquidbounce.utils.inventory.InventoryRequirements
import net.minecraft.world.entity.monster.zombie.Husk
import net.minecraft.world.item.Items

class AutoMaceBlockedSwapGameTest : SingleplayerGameTest(TestWorld.VOID, {
    context.restoring(ModuleAutoMace) {
        run("gamemode survival $playerName")
        run("difficulty easy")
        run("item replace entity $playerName hotbar.1 with minecraft:wind_charge")
        run("item replace entity $playerName inventory.5 with minecraft:mace")
        run("summon minecraft:husk 4.5 64 4.5 {NoAI:1b,PersistenceRequired:1b}")
        awaitClient("the target and wind charge") { mc ->
            checkNotNull(mc.player).inventory.getItem(1).item == Items.WIND_CHARGE &&
                checkNotNull(mc.level).entitiesForRendering().any { it is Husk }
        }
        configure(ModuleAutoMace.inventoryConstraints, "Requires" to EnumSet.of(InventoryRequirements.OPEN_INVENTORY))
        configure(ModuleAutoMace, "WindChargeClutch" to true, "AutoMove" to false, "AutoSwap" to true)
        enable(ModuleAutoMace)
        run("tp $playerName 5.125 76 0.5 0 0")
        awaitClient("the player starting to fall") { mc ->
            val player = checkNotNull(mc.player)
            player.y > 70 && player.deltaMovement.y < 0
        }
        client { mc ->
            ModuleAutoMace.heldSlot = checkNotNull(mc.player).inventory.selectedSlot
            ModuleAutoMace.target = checkNotNull(mc.level).entitiesForRendering().filterIsInstance<Husk>().first()
            ModuleAutoMace.peakY = 76.0
            ModuleAutoMace.enter(ModuleAutoMace.Phase.TRACK)
        }
        awaitClient("the clutch to throw despite the blocked mace swap", timeout = 60) { mc ->
            checkNotNull(mc.player).inventory.getItem(1).isEmpty
        }
        ticks(5)
        check(carried("minecraft:wind_charge") == 0)
    }
})

class AutoMaceGlideInventoryGameTest : SingleplayerGameTest(TestWorld.VOID, {
    context.restoring(ModuleAutoMace) {
        run("gamemode survival $playerName")
        run("difficulty easy")
        run("item replace entity $playerName armor.chest with minecraft:elytra")
        run("summon minecraft:husk 0.5 64 4.5 {NoAI:1b,PersistenceRequired:1b}")
        configure(ModuleAutoMace, "ElytraChase" to true, "AutoMove" to false)
        enable(ModuleAutoMace)
        run("tp $playerName 0.5 76 0.5 0 -45")
        awaitClient("the falling player aligned for an elytra chase") { mc ->
            val player = checkNotNull(mc.player)
            player.y > 70 && player.deltaMovement.y < 0 && RotationManager.actualServerRotation.pitch < -44
        }
        client { mc ->
            val player = checkNotNull(mc.player)
            ModuleAutoMace.target = checkNotNull(mc.level).entitiesForRendering().filterIsInstance<Husk>().first()
            ModuleAutoMace.enter(ModuleAutoMace.Phase.GLIDE_PREPARE)
            InventoryManager.isInventoryOpenServerSide = true
            try {
                ModuleAutoMace.updateGlideRotation(player)
                check(!player.isFallFlying) { "gliding started with the inventory open" }
            } finally {
                InventoryManager.isInventoryOpenServerSide = false
            }
            ModuleAutoMace.updateGlideRotation(player)
            check(player.isFallFlying) { "gliding did not start once the inventory closed" }
        }
    }
})
