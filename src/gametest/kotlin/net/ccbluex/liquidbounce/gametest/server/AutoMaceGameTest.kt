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

import net.ccbluex.liquidbounce.features.module.modules.combat.ModuleAutoWeapon
import com.mojang.authlib.GameProfile
import net.ccbluex.gametest.harness.GameTestScope
import net.ccbluex.gametest.harness.ServerGameTest
import net.ccbluex.gametest.harness.SingleplayerGameTest
import net.ccbluex.gametest.harness.action.awaitServer
import net.ccbluex.gametest.harness.action.give
import net.ccbluex.liquidbounce.features.module.modules.combat.automace.ModuleAutoMace
import net.ccbluex.liquidbounce.gametest.carried
import net.ccbluex.liquidbounce.gametest.harness.disable
import net.ccbluex.liquidbounce.gametest.harness.enable
import net.ccbluex.liquidbounce.gametest.harness.setting
import net.ccbluex.liquidbounce.gametest.restoring
import net.fabricmc.fabric.api.entity.FakePlayer
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.InteractionHand
import net.minecraft.world.damagesource.DamageSource
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.ai.attributes.Attributes
import net.minecraft.world.entity.monster.zombie.Husk
import net.minecraft.world.item.Items
import net.minecraft.world.level.GameType
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.sqrt

private const val TARGET = "@e[type=minecraft:husk,tag=automace_test,limit=1]"
private const val TARGET_HEALTH = 300
private const val CHARGES = 16
private const val MACE_SLOT = 2
private val SETTINGS = listOf(
    "AutoMove", "AutoSwap", "ShieldSmash", "SpearChase",
    "ElytraChase", "AirPearlStrike", "PearlBoost", "HighAltitude",
)

class AutoMaceGameTest : ServerGameTest({
    val settings = client {
        SETTINGS.associateWith { ModuleAutoMace.setting<Boolean>(it).get() }
    }
    try {
        val pursuits = listOf(Pursuit.WIND, Pursuit.SPEAR, Pursuit.ELYTRA, Pursuit.ELYTRA_WORN, Pursuit.PEARL)
        pursuits.forEach { testSmash(it) }
    } finally {
        disable(ModuleAutoMace)
        client { settings.forEach { (name, value) -> ModuleAutoMace.setting<Boolean>(name).set(value) } }
    }
})

class AutoMacePearlBoostGameTest : ServerGameTest({ testPearlBoost(Pursuit.PEARL_BOOST) })

class AutoMaceHighAltitudeGameTest : ServerGameTest({ testPearlBoost(Pursuit.HIGH_ALTITUDE) })

class AutoMaceShieldSmashGameTest : SingleplayerGameTest({
    val server = client { checkNotNull(it.singleplayerServer) }
    val y = origin.y
    val shieldSmash = AtomicBoolean()
    server.execute {
        val level = server.overworld()
        val defender = object : FakePlayer(level, GameProfile(UUID.randomUUID(), SHIELD_TARGET)) {
            private var shieldDisabled = false

            override fun tick() {
                super.tick()
                if (isUsingItem) updateUsingItem(useItem)
            }

            override fun isInvulnerableTo(level: ServerLevel, source: DamageSource) = false

            override fun hurtServer(level: ServerLevel, source: DamageSource, amount: Float): Boolean {
                val weapon = source.weaponItem?.item
                val wasBlocking = isBlocking
                val previousHealth = health
                val hurt = super.hurtServer(level, source, amount)
                if (weapon == Items.IRON_AXE && wasBlocking && !isBlocking && health == previousHealth) {
                    shieldDisabled = true
                }
                if (shieldDisabled && weapon == Items.MACE && health < previousHealth) {
                    shieldSmash.set(true)
                }
                return hurt
            }
        }
        defender.setGameMode(GameType.SURVIVAL)
        defender.snapTo(0.5, y.toDouble(), 2.3, 180f, 0f)
        defender.yHeadRot = 180f
        defender.setItemSlot(EquipmentSlot.OFFHAND, Items.SHIELD.defaultInstance)
        checkNotNull(defender.getAttribute(Attributes.MAX_HEALTH)).baseValue = TARGET_HEALTH.toDouble()
        defender.health = TARGET_HEALTH.toFloat()
        server.playerList.broadcastAll(ClientboundPlayerInfoUpdatePacket.createPlayerInitializing(listOf(defender)))
        level.addNewPlayer(defender)
        defender.startUsingItem(InteractionHand.OFF_HAND)
    }
    testShieldSmash(shieldSmash)
})

private const val SHIELD_TARGET = "AutoMaceShield"
private const val AXE_SLOT = 3

private fun GameTestScope.testShieldSmash(shieldSmash: AtomicBoolean) {
    context.restoring(ModuleAutoMace, ModuleAutoWeapon) {
        val y = origin.y
        run("fill -4 ${y - 1} -4 4 ${y - 1} 6 minecraft:stone")
        run("clear $playerName")
        run("gamemode survival $playerName")
        run("tp $playerName 0.5 $y 0.5 0 0")
        run("item replace entity $playerName hotbar.0 with minecraft:iron_sword")
        run("item replace entity $playerName hotbar.1 with minecraft:wind_charge 1")
        run("item replace entity $playerName hotbar.$MACE_SLOT with minecraft:mace")
        run("item replace entity $playerName hotbar.$AXE_SLOT with minecraft:iron_axe")
        awaitClient("the defender to raise its shield") { mc ->
            checkNotNull(mc.level).players().any { it.name.string == SHIELD_TARGET && it.isBlocking }
        }
        ticks(20)
        client {
            val enabled = setOf("AutoSwap", "ShieldSmash")
            for (name in SETTINGS) ModuleAutoMace.setting<Boolean>(name).set(name in enabled)
        }
        enable(ModuleAutoWeapon)
        enable(ModuleAutoMace)
        awaitClient("an axe hit against the shield followed by mace damage", timeout = 120) {
            shieldSmash.get()
        }
    }
}

private enum class Pursuit(
    val distance: Double,
    val height: Int,
    val setting: String? = null,
    val interceptHeight: Int = 0,
) {
    WIND(2.4, 0),
    SPEAR(7.4, 0, "SpearChase"),
    ELYTRA(10.0, 0, "ElytraChase"),
    ELYTRA_WORN(10.0, 0, "ElytraChase"),
    PEARL(7.0, 5, "AirPearlStrike"),
    PEARL_BOOST(5.8, 0, "PearlBoost", 6),
    HIGH_ALTITUDE(5.8, 0, "HighAltitude", 20);

    val isGlide get() = this == ELYTRA || this == ELYTRA_WORN
}

private fun GameTestScope.testPearlBoost(pursuit: Pursuit) {
    val settings = client {
        SETTINGS.associateWith { ModuleAutoMace.setting<Boolean>(it).get() }
    }
    try {
        startPursuit(pursuit)
        val minY = origin.y + pursuit.interceptHeight
        awaitServer("entity @a[name=$playerName,x=-16,y=$minY,z=-16,dx=32,dy=64,dz=32]", timeout = 120)
        check(carried("minecraft:ender_pearl") == 0) { "expected the ender pearl to be thrown" }
        check(carried("minecraft:wind_charge") == 0) { "expected the wind charge to intercept the pearl" }
    } finally {
        disable(ModuleAutoMace)
        client { settings.forEach { (name, value) -> ModuleAutoMace.setting<Boolean>(name).set(value) } }
    }
}

private fun GameTestScope.startPursuit(pursuit: Pursuit) {
    prepareArena(pursuit)
    client {
        val enabled = setOf("AutoMove", "AutoSwap", pursuit.setting)
        for (name in SETTINGS) {
            ModuleAutoMace.setting<Boolean>(name).set(name in enabled)
        }
    }
    enable(ModuleAutoMace)
}

private fun GameTestScope.testSmash(pursuit: Pursuit) {
    startPursuit(pursuit)
    if (pursuit.isGlide) {
        awaitClient("AutoMace to start gliding") { mc ->
            val player = checkNotNull(mc.player)
            player.isFallFlying && player.getItemBySlot(EquipmentSlot.CHEST).`is`(Items.ELYTRA)
        }
    }
    awaitClient("the $pursuit pursuit to damage the target with the mace", timeout = 120) { mc ->
        val inventory = checkNotNull(mc.player).inventory
        val target = checkNotNull(mc.level).entitiesForRendering().filterIsInstance<Husk>().singleOrNull()
        inventory.getItem(MACE_SLOT).damageValue > 0 && target != null && target.health < TARGET_HEALTH
    }
    if (pursuit.isGlide) {
        awaitClient("the player to land after the elytra strike") { mc -> checkNotNull(mc.player).onGround() }
    }
    disable(ModuleAutoMace)
    awaitServer("entity @e[type=minecraft:husk,tag=automace_test,nbt=!{Health:${TARGET_HEALTH}.0f}]")
    when (pursuit) {
        Pursuit.PEARL -> check(carried("minecraft:ender_pearl") == 1) { "expected one pearl to be thrown" }
        else -> check(carried("minecraft:wind_charge") < CHARGES) { "expected a wind charge launch" }
    }
    if (pursuit.isGlide) {
        val worn = if (pursuit == Pursuit.ELYTRA_WORN) "elytra" else "diamond_chestplate"
        val stored = if (pursuit == Pursuit.ELYTRA_WORN) "diamond_chestplate" else "elytra"
        awaitServer("items entity $playerName armor.chest minecraft:$worn")
        awaitServer("items entity $playerName inventory.3 minecraft:$stored")
    }
}

private fun GameTestScope.prepareArena(pursuit: Pursuit) {
    val y = origin.y
    run("difficulty easy")
    run("fill -10 ${y - 1} -10 12 ${y - 1} 15 minecraft:stone")
    run("kill $TARGET")
    run("clear $playerName")
    run("gamemode survival $playerName")
    run("tp $playerName 0.5 $y 0.5 90 0")
    run("effect give $playerName instant_health 1 5 true")
    give("minecraft:iron_sword")
    when {
        pursuit == Pursuit.PEARL -> give("minecraft:ender_pearl", 2)
        pursuit.interceptHeight > 0 -> {
            give("minecraft:wind_charge")
            run("item replace entity $playerName hotbar.3 with minecraft:ender_pearl")
        }
        else -> give("minecraft:wind_charge", CHARGES)
    }
    run("item replace entity $playerName hotbar.$MACE_SLOT with minecraft:mace")
    if (pursuit == Pursuit.SPEAR) {
        give("minecraft:iron_spear[enchantments={lunge:3}]")
    }
    if (pursuit.isGlide) {
        val worn = if (pursuit == Pursuit.ELYTRA_WORN) "elytra" else "diamond_chestplate"
        val stored = if (pursuit == Pursuit.ELYTRA_WORN) "diamond_chestplate" else "elytra"
        run("item replace entity $playerName armor.chest with minecraft:$worn")
        run("item replace entity $playerName inventory.3 with minecraft:$stored")
    }
    val diagonal = if (pursuit.isGlide) pursuit.distance / sqrt(2.0) else 0.0
    val depth = if (diagonal > 0) diagonal else pursuit.distance
    val targetData = "{Tags:[\"automace_test\"],Silent:1b,PersistenceRequired:1b}"
    run("summon minecraft:husk ${0.5 + diagonal} ${y + pursuit.height} ${0.5 + depth} $targetData")
    run("attribute $TARGET minecraft:movement_speed base set 0")
    run("attribute $TARGET minecraft:max_health base set $TARGET_HEALTH")
    run("data merge entity $TARGET {Health:${TARGET_HEALTH}.0f}")
    if (pursuit == Pursuit.PEARL) {
        run("data merge entity $TARGET {NoGravity:1b,NoAI:1b,OnGround:0b}")
    }
    awaitClient("the prepared target and equipment") { mc ->
        val player = checkNotNull(mc.player)
        val target = checkNotNull(mc.level).entitiesForRendering().filterIsInstance<Husk>().singleOrNull()
        val hasMace = player.inventory.getItem(MACE_SLOT).`is`(Items.MACE)
        target?.health == TARGET_HEALTH.toFloat() && player.onGround() && hasMace
    }
    ticks(20)
}
