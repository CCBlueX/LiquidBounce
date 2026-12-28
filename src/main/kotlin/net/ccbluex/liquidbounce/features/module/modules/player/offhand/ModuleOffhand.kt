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
package net.ccbluex.liquidbounce.features.module.modules.player.offhand

import com.mojang.blaze3d.platform.InputConstants
import net.ccbluex.liquidbounce.config.types.group.ToggleableValueGroup
import net.ccbluex.liquidbounce.config.types.list.Tagged
import net.ccbluex.liquidbounce.event.EventManager
import net.ccbluex.liquidbounce.event.events.KeyEvent
import net.ccbluex.liquidbounce.event.events.RefreshArrayListEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.event.requires
import net.ccbluex.liquidbounce.features.global.GlobalSettingsTarget
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.features.module.modules.combat.crystalaura.ModuleCrystalAura
import net.ccbluex.liquidbounce.features.module.modules.combat.killaura.ModuleKillAura
import net.ccbluex.liquidbounce.features.module.modules.player.ModuleEagle
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.ModuleScaffold
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.ScaffoldBlockItemSelection
import net.ccbluex.liquidbounce.utils.client.Chronometer
import net.ccbluex.liquidbounce.utils.client.isNewerThanOrEquals1_16
import net.ccbluex.liquidbounce.utils.client.usesViaFabricPlus
import net.ccbluex.liquidbounce.utils.combat.CustomTargets
import net.ccbluex.liquidbounce.utils.inventory.HotbarItemSlot
import net.ccbluex.liquidbounce.utils.inventory.InventoryAction
import net.ccbluex.liquidbounce.utils.inventory.ItemSlot
import net.ccbluex.liquidbounce.utils.inventory.PlayerInventoryConstraints
import net.ccbluex.liquidbounce.utils.inventory.Slots
import net.ccbluex.liquidbounce.utils.inventory.inventoryPlan
import net.ccbluex.liquidbounce.utils.item.getPotionEffects
import net.ccbluex.liquidbounce.utils.item.isSword
import net.ccbluex.liquidbounce.utils.network.sendHeldItemChange
import net.ccbluex.liquidbounce.utils.network.sendSwapItemWithOffhand
import net.minecraft.core.component.DataComponents
import net.minecraft.world.effect.MobEffects
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import java.util.function.Predicate
import kotlin.random.Random

/**
 * Offhand module
 *
 * Manages your offhand.
 */
object ModuleOffhand : ClientModule("Offhand", ModuleCategories.PLAYER, aliases = listOf("AutoTotem")) {

    private val inventoryConstraints = tree(PlayerInventoryConstraints())
    private val switchMode by enumChoice(
        "SwitchMode",
        default = if (!usesViaFabricPlus) SwitchMode.SWITCH else SwitchMode.AUTOMATIC
    )
    private val switchDelay by intRange("SwitchDelay", 0..0, 0..500, "ms")
    private val cycleSlots by key("Cycle", InputConstants.KEY_H)

    private object Gapple : ToggleableValueGroup(this, "Gapple", true) {
        object WhileHoldingSword : ToggleableValueGroup(this, "WhileHoldingSword", true) {
            val onlyWhileKa by boolean("OnlyWhileKillAura", true)
        }

        val gappleBind by key("GappleBind")

        init {
            tree(WhileHoldingSword)
        }
    }

    private object Crystal : ToggleableValueGroup(this, "Crystal", true) {
        val onlyWhileCa by boolean("OnlyWhileCrystalAura", false)
        val whenNoTotems by boolean("WhenNoTotems", true)
        val crystalBind by key("CrystalBind")
    }

    private object Strength : ToggleableValueGroup(this, "StrengthPotion", false) {
        val onlyWhileHoldingSword by boolean("OnlyWhileHoldingSword", true)
        val onlyWhileKa by boolean("OnlyWhileKillAura", true)
        val strengthBind by key("StrengthBind")
    }

    private object Block : ToggleableValueGroup(this, "Block", false) {
        val whileScaffold by boolean("WhileScaffold", true)
        val whileEagle by boolean("WhileEagle", true)
    }

    init {
        treeAll(
            Totem,
            Crystal,
            Gapple,
            Strength,
            Block,
        )
    }

    internal val customTargets = tree(CustomTargets(this, GlobalSettingsTarget.combat))

    private val INVENTORY_MAIN_PRIORITY = Slots.Inventory + Slots.Hotbar
    private val INVENTORY_HOTBAR_PRIORITY = Slots.Hotbar + Slots.Inventory
    private val chronometer = Chronometer()

    /**
     * Where in the delay range the delay until the next switch lies.
     */
    private var delayRoll = 0f
    private var activeMode: Mode = Mode.NONE
    private var lastMode: Mode? = null
    private var lastTagMode: Mode = Mode.NONE
    private var staticMode = Mode.NONE
    private var last: LastSwitch? = null

    override val tag: String
        get() = activeMode.modeName

    override fun onEnabled() {
        staticMode = when {
            Crystal.enabled && Mode.CRYSTAL.canCycleTo() -> Mode.CRYSTAL
            Gapple.enabled -> Mode.GAPPLE
            Totem.enabled && !Totem.Health.enabled -> Mode.TOTEM
            else -> Mode.NONE
        }
    }

    @Suppress("unused")
    val keyHandler = handler<KeyEvent> {
        if (it.action != InputConstants.PRESS) {
            return@handler
        }

        when (it.key.value) {
            Gapple.gappleBind.value -> Mode.GAPPLE.onBindPress()
            Crystal.crystalBind.value -> Mode.CRYSTAL.onBindPress()
            Strength.strengthBind.value -> {
                // since we can't cycle to strength, its status has to be checked here
                if (Strength.enabled) {
                    Mode.STRENGTH.onBindPress()
                }
            }

            cycleSlots.value -> {
                val entries = Mode.entries
                val startIndex = staticMode.ordinal
                var index = (startIndex + 1) % entries.size

                while (index != startIndex) {
                    val mode = entries[index]
                    if (mode.canCycleTo()) {
                        staticMode = mode
                        return@handler
                    }

                    index = (index + 1) % entries.size
                }
            }
        }
    }

    @Suppress("unused")
    private val equip = inventoryPlan(inventoryConstraints) {
        val mode = wantedMode()
        activeMode = mode

        if (activeMode != lastTagMode) {
            EventManager.callEvent(RefreshArrayListEvent)
            lastTagMode = activeMode
        }

        if (activeMode != lastMode && lastMode == Mode.TOTEM) {
            if (!Totem.switchBackStarted) {
                Totem.switchBack.reset()
            }

            Totem.switchBackStarted = true
            if (!Totem.switchBack.hasElapsed(Totem.switchBackDelay.toLong())) {
                return@inventoryPlan
            }
        }

        Totem.switchBackStarted = false

        if (!chronometer.hasElapsed(delayOf(activeMode))) {
            return@inventoryPlan
        }

        val slot = mode.getSlot() ?: return@inventoryPlan

        // the item is already located in Off-hand slot
        if (slot == HotbarItemSlot.OFFHAND) {
            lastMode = mode
            return@inventoryPlan
        }

        // The swap moves this item into the source slot; the totem is only passing through the offhand.
        val previousOffhandItem = player.offhandItem.item
        val stack = slot.itemStack.copy()
        val actions = switchMode.performSwitch(slot)
        if (actions.isNotEmpty() && (mode != Mode.TOTEM || !Totem.send(actions))) {
            // Once the switch took the item out of its slot, the run has to get to the end
            requires { wantedMode() == mode || !ItemStack.matches(slot.itemStack, stack) }
            perform(actions)
        }

        // Keep the displaced item across totem refills and while it is being restored.
        if (Totem.Health.switchBack && mode == Mode.TOTEM && lastMode != Mode.TOTEM) {
            last = LastSwitch(previousOffhandItem, slot)
        }
        lastMode = mode
        resetDelay()
    }

    private fun wantedMode(): Mode {
        Mode.entries.firstOrNull(Mode::shouldEquip)?.let { return it }

        return if (Totem.Health.switchBack && lastMode == Mode.TOTEM && Mode.BACK.getSlot() != null) {
            Mode.BACK
        } else {
            staticMode
        }
    }

    private fun delayOf(mode: Mode): Long {
        val range = mode.getDelay()
        val delay = range.first + (range.last - range.first) * delayRoll
        val factor = if (mode == Mode.TOTEM) Totem.Urgency.delayFactor() else 1f
        return (delay * factor).toLong()
    }

    private fun resetDelay() {
        chronometer.reset()
        delayRoll = Random.nextFloat()
    }

    private fun performSwitch(from: ItemSlot, smart: Boolean): List<InventoryAction.Click> {
        return if (smart && from is HotbarItemSlot) {
            val selectedSlot = player.inventory.selectedSlot
            val targetSlot = from.inventorySlot
            if (selectedSlot != targetSlot) {
                network.sendHeldItemChange(targetSlot)
            }
            network.sendSwapItemWithOffhand()
            if (selectedSlot != targetSlot) {
                network.sendHeldItemChange(selectedSlot)
            }
            emptyList()
        } else {
            buildList(3) {
                this += InventoryAction.Click.performPickup(slot = from)
                this += InventoryAction.Click.performPickup(slot = HotbarItemSlot.OFFHAND)
                if (!player.offhandItem.isEmpty) {
                    this += InventoryAction.Click.performPickup(slot = from)
                }
            }
        }
    }

    private data class LastSwitch(val item: Item, val slot: ItemSlot)

    fun isOperating() = running && activeMode != Mode.NONE

    private enum class Mode(
        val modeName: String,
        private val item: Predicate<ItemStack>? = null,
        private val fallBackItem: Predicate<ItemStack>? = null,
    ) {
        TOTEM("Totem", Predicate { it.has(DataComponents.DEATH_PROTECTION) }) {
            override fun shouldEquip() = Totem.shouldEquip()

            override fun getDelay() = Totem.switchDelay

            override fun getPrioritizedInventoryPart() = 1

            override fun getSlot(): ItemSlot? {
                val slot = super.getSlot()
                if (slot == null && Crystal.enabled && Crystal.whenNoTotems) {
                    return CRYSTAL.getSlot()
                }

                return slot
            }

            override fun canCycleTo() = Totem.enabled
        },
        STRENGTH("Strength", Predicate { stack ->
            stack.`is`(Items.POTION) && stack.getPotionEffects().any { it.effect == MobEffects.STRENGTH }
        }) {
            override fun shouldEquip(): Boolean {
                val killAura = Strength.onlyWhileKa && !ModuleKillAura.running
                if (!Strength.enabled || killAura || player.hasEffect(MobEffects.STRENGTH)) {
                    return false
                }

                return player.mainHandItem.isSword || !Strength.onlyWhileHoldingSword
            }
        },
        GAPPLE("Gapple", Items.ENCHANTED_GOLDEN_APPLE, Items.GOLDEN_APPLE) {
            override fun shouldEquip(): Boolean {
                if (!Gapple.enabled) {
                    return false
                }

                if (player.mainHandItem.isSword && Gapple.WhileHoldingSword.enabled) {
                    return if (Gapple.WhileHoldingSword.onlyWhileKa) {
                        ModuleKillAura.running
                    } else {
                        true
                    }
                }

                return false
            }

            override fun canCycleTo() = Gapple.enabled
        },
        CRYSTAL("Crystal", Items.END_CRYSTAL) {
            override fun canCycleTo() = Crystal.enabled && (!Crystal.onlyWhileCa || ModuleCrystalAura.running)
        },
        BLOCK("Block", ScaffoldBlockItemSelection::isValidBlock) {
            override fun shouldEquip(): Boolean =
                Block.enabled &&
                    ((Block.whileEagle && ModuleEagle.enabled) || (Block.whileScaffold && ModuleScaffold.enabled))

            override fun canCycleTo() = Block.enabled
        },
        BACK("Back") {
            override fun getSlot(): ItemSlot? {
                return last?.let {
                    if (it.item == it.slot.itemStack.item) it.slot else null
                }
            }
        },
        NONE("None");

        constructor(
            modeName: String,
            item: Item,
            fallBackItem: Item? = null,
        ) : this(modeName, { it.`is`(item) }, fallBackItem?.let { item -> { it.`is`(item) } })

        private var modeBeforeDirectSwitch: Mode? = null

        open fun shouldEquip() = false

        open fun getDelay() = switchDelay

        open fun canCycleTo() = false

        /**
         * 0 = Main inventory
         * 1 = Hotbar
         */
        open fun getPrioritizedInventoryPart() = 0

        fun onBindPress() {
            if (activeMode == this && modeBeforeDirectSwitch != null && modeBeforeDirectSwitch!!.canCycleTo()) {
                staticMode = modeBeforeDirectSwitch!!
                modeBeforeDirectSwitch = null
            } else if (canCycleTo()) {
                modeBeforeDirectSwitch = staticMode
                staticMode = this
            } else {
                modeBeforeDirectSwitch = null
            }
        }

        open fun getSlot(): ItemSlot? {
            if (item == null) {
                return null
            }

            if (item.test(player.offhandItem)) {
                return HotbarItemSlot.OFFHAND
            }

            val slots = if (getPrioritizedInventoryPart() == 0) {
                INVENTORY_MAIN_PRIORITY
            } else {
                INVENTORY_HOTBAR_PRIORITY
            }

            var itemSlot = slots.findSlot(item)
            if (itemSlot == null && fallBackItem != null) {
                if (fallBackItem.test(player.offhandItem)) {
                    return HotbarItemSlot.OFFHAND
                }

                itemSlot = slots.findSlot(fallBackItem)
            }

            return itemSlot
        }
    }

    @Suppress("unused")
    private enum class SwitchMode(override val tag: String) : Tagged {
        /**
         * Pickup, but it performs a SWAP_ITEM_WITH_OFFHAND action whenever possible to send fewer packets.
         * Works on all versions.
         *
         * It's not the default because some servers kick you when you perform a SWAP_ITEM_WITH_OFFHAND action
         * often and quickly.
         */
        SMART("Smart") {
            override fun performSwitch(from: ItemSlot) = performSwitch(from, true)
        },

        /**
         * Performs a switch action, works on 1.16.
         * The best method on newer servers.
         */
        SWITCH("Switch") {
            override fun performSwitch(from: ItemSlot) = listOf(
                InventoryAction.Click.performSwap(
                    from = from,
                    to = HotbarItemSlot.OFFHAND
                )
            )
        },

        /**
         * Performs 2-3 a pickup actions.
         * Works on all versions.
         */
        PICKUP("PickUp") {
            override fun performSwitch(from: ItemSlot) = performSwitch(from, false)
        },

        /**
         * Chooses the switch action based on the version. Only works if vfp is installed.
         */
        AUTOMATIC("Automatic") {
            override fun performSwitch(from: ItemSlot): List<InventoryAction.Click> {
                return if (isNewerThanOrEquals1_16) {
                    SWITCH.performSwitch(from)
                } else {
                    PICKUP.performSwitch(from)
                }
            }
        };

        abstract fun performSwitch(from: ItemSlot): List<InventoryAction.Click>
    }

}
