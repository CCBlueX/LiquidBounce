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
package net.ccbluex.liquidbounce.features.module.modules.combat.aimbot.autobow.enshuu

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.component.DataComponents
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.world.effect.MobEffects
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.ai.attributes.AttributeModifier
import net.minecraft.world.entity.ai.attributes.Attributes
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.BlockItem
import net.minecraft.world.item.BowItem
import net.minecraft.world.item.BucketItem
import net.minecraft.world.item.CrossbowItem
import net.minecraft.world.item.EggItem
import net.minecraft.world.item.EnderpearlItem
import net.minecraft.world.item.FireChargeItem
import net.minecraft.world.item.FishingRodItem
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.PotionItem
import net.minecraft.world.item.ShieldItem
import net.minecraft.world.item.SnowballItem
import net.minecraft.world.item.WindChargeItem
import net.minecraft.world.level.EmptyBlockGetter
import net.minecraft.world.level.block.BasePressurePlateBlock
import net.minecraft.world.level.block.BedBlock
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.DoorBlock
import net.minecraft.world.level.block.FenceBlock
import net.minecraft.world.level.block.FenceGateBlock
import net.minecraft.world.level.block.LadderBlock
import net.minecraft.world.level.block.ScaffoldingBlock
import net.minecraft.world.level.block.ShulkerBoxBlock
import net.minecraft.world.level.block.SlabBlock
import net.minecraft.world.level.block.StairBlock
import net.minecraft.world.level.block.TrapDoorBlock
import net.minecraft.world.level.block.VineBlock
import net.minecraft.world.level.block.WallBlock
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.properties.SlabType
import net.minecraft.world.level.material.Fluids
import kotlin.math.abs

/**
 * Unified Block/Voxel/POI (0..24), Held Item (0..17), Armor, Entity, and Effect-RGB
 * classifiers matching Enshuu-Neo's training pipeline (`Classifiers.java`).
 */
@Suppress("MagicNumber")
internal object EnshuuClassifiers {

    // Unified 25-class Block / Voxel / BEV-POI palette
    const val AIR_NONE = 0
    const val SOLID_FULL = 1
    const val SLAB_BOTTOM = 2
    const val SLAB_TOP = 3
    const val STAIRS = 4
    const val FENCE_WALL = 5
    const val ICE = 6
    const val SOUL_SAND = 7
    const val PRESSURE_PLATE = 8
    const val DOOR_GATE_TRAPDOOR = 9
    const val CLIMBABLE = 10
    const val WATER = 11
    const val COBWEB = 12
    const val HAZARD = 13
    const val LAVA = 14
    const val OBSIDIAN_BEDROCK = 15
    const val WORKSTATION = 16
    const val CHEST_STORAGE = 17
    const val IRON_GOLD_BLOCK = 18
    const val DIAMOND_BLOCK = 19
    const val EMERALD_BLOCK = 20
    const val BED = 21
    const val ITEM_OTHER_EQUIP = 22
    const val ITEM_RESOURCE = 23
    const val OTHER_PLAYER = 24

    // Unified 18-class Held Item palette
    const val ITEM_NONE_OTHER = 0
    const val ITEM_BOW = 1
    const val ITEM_CROSSBOW = 2
    const val ITEM_FISHING_ROD = 3
    const val ITEM_SHIELD = 4
    const val ITEM_BLOCK = 5
    const val ITEM_WATER_BUCKET = 6
    const val ITEM_LAVA_BUCKET = 7
    const val ITEM_GOOD_POTION = 8
    const val ITEM_BAD_POTION = 9
    const val ITEM_ENDER_PEARL = 10
    const val ITEM_THROWABLE = 11
    const val ITEM_FOOD = 12
    const val ITEM_SWORD = 13
    const val ITEM_AXE = 14
    const val ITEM_MINING_TOOL = 15
    const val ITEM_TNT_SPECIAL = 16
    const val ITEM_ARMOR_EQUIP = 17

    private val RESOURCE_ITEM_PATHS = setOf(
        "iron_ingot", "gold_ingot", "diamond", "emerald",
        "iron_nugget", "gold_nugget", "raw_iron", "raw_gold",
        "netherite_ingot", "netherite_scrap",
    )

    private val BLOCK_PATH_CLASSES = mapOf(
        "emerald_block" to EMERALD_BLOCK,
        "emerald_ore" to EMERALD_BLOCK,
        "deepslate_emerald_ore" to EMERALD_BLOCK,
        "diamond_block" to DIAMOND_BLOCK,
        "diamond_ore" to DIAMOND_BLOCK,
        "deepslate_diamond_ore" to DIAMOND_BLOCK,
        "iron_block" to IRON_GOLD_BLOCK,
        "gold_block" to IRON_GOLD_BLOCK,
        "raw_iron_block" to IRON_GOLD_BLOCK,
        "raw_gold_block" to IRON_GOLD_BLOCK,
        "iron_ore" to IRON_GOLD_BLOCK,
        "deepslate_iron_ore" to IRON_GOLD_BLOCK,
        "gold_ore" to IRON_GOLD_BLOCK,
        "deepslate_gold_ore" to IRON_GOLD_BLOCK,
        "chest" to CHEST_STORAGE,
        "trapped_chest" to CHEST_STORAGE,
        "ender_chest" to CHEST_STORAGE,
        "barrel" to CHEST_STORAGE,
        "crafting_table" to WORKSTATION,
        "furnace" to WORKSTATION,
        "blast_furnace" to WORKSTATION,
        "smoker" to WORKSTATION,
        "anvil" to WORKSTATION,
        "chipped_anvil" to WORKSTATION,
        "damaged_anvil" to WORKSTATION,
        "enchanting_table" to WORKSTATION,
        "brewing_stand" to WORKSTATION,
        "obsidian" to OBSIDIAN_BEDROCK,
        "crying_obsidian" to OBSIDIAN_BEDROCK,
        "bedrock" to OBSIDIAN_BEDROCK,
        "reinforced_deepslate" to OBSIDIAN_BEDROCK,
        "lava" to LAVA,
        "cactus" to HAZARD,
        "sweet_berry_bush" to HAZARD,
        "fire" to HAZARD,
        "soul_fire" to HAZARD,
        "magma_block" to HAZARD,
        "campfire" to HAZARD,
        "soul_campfire" to HAZARD,
        "cobweb" to COBWEB,
        "water" to WATER,
        "weeping_vines" to CLIMBABLE,
        "weeping_vines_plant" to CLIMBABLE,
        "twisting_vines" to CLIMBABLE,
        "twisting_vines_plant" to CLIMBABLE,
        "cave_vines" to CLIMBABLE,
        "cave_vines_plant" to CLIMBABLE,
        "soul_sand" to SOUL_SAND,
        "soul_soil" to SOUL_SAND,
        "ice" to ICE,
        "packed_ice" to ICE,
        "blue_ice" to ICE,
        "frosted_ice" to ICE,
    )

    class BlockLookupTables {
        private val nStates = Block.BLOCK_STATE_REGISTRY.size()
        val stateToVoxelClass = ByteArray(nStates)
        val stateToBevPoi = ByteArray(nStates)
        val stateIsWater = BooleanArray(nStates)
        val stateIsLava = BooleanArray(nStates)
        val stateHasCollision = BooleanArray(nStates)
        val stateMinY = FloatArray(nStates)
        val stateMaxY = FloatArray(nStates)

        val speedRgb: Int = MobEffects.SPEED.value().color and 0xFFFFFF
        val slownessRgb: Int = MobEffects.SLOWNESS.value().color and 0xFFFFFF
        val jumpBoostRgb: Int = MobEffects.JUMP_BOOST.value().color and 0xFFFFFF

        init {
            for (id in 0 until nStates) {
                val state = Block.BLOCK_STATE_REGISTRY.byId(id) ?: continue
                val fs = state.fluidState
                val isWater = !fs.isEmpty && (fs.`is`(Fluids.WATER) || fs.`is`(Fluids.FLOWING_WATER))
                val isLava = !fs.isEmpty && (fs.`is`(Fluids.LAVA) || fs.`is`(Fluids.FLOWING_LAVA))
                stateIsWater[id] = isWater
                stateIsLava[id] = isLava

                var hasCol = false
                var minY = 0.0f
                var maxY = 1.0f
                @Suppress("TooGenericExceptionCaught")
                try {
                    val shape = state.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO)
                    if (!shape.isEmpty) {
                        hasCol = true
                        minY = shape.min(Direction.Axis.Y).toFloat()
                        maxY = shape.max(Direction.Axis.Y).toFloat()
                    }
                } catch (_: Throwable) {
                    hasCol = !state.isAir && state.fluidState.isEmpty
                }
                stateHasCollision[id] = hasCol
                stateMinY[id] = minY
                stateMaxY[id] = maxY

                val cls = classifyBlockState(state, isWater, isLava, hasCol)
                stateToVoxelClass[id] = cls.toByte()
                stateToBevPoi[id] = (if (cls >= 4) cls else 0).toByte()
            }
        }
    }

    val tables: BlockLookupTables by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        BlockLookupTables()
    }

    fun stateId(state: BlockState): Int {
        val id = Block.BLOCK_STATE_REGISTRY.getId(state)
        return if (id >= 0) id else 0
    }

    fun rgbMatch(r: Int, g: Int, b: Int, targetRgb: Int): Boolean {
        val tr = (targetRgb shr 16) and 0xFF
        val tg = (targetRgb shr 8) and 0xFF
        val tb = targetRgb and 0xFF
        return abs(r - tr) <= 12 && abs(g - tg) <= 12 && abs(b - tb) <= 12
    }

    fun classifyEntityType(entity: Entity): Int {
        if (entity is ItemEntity) {
            return if (isResourceItem(entity.item)) {
                EnshuuInferenceClient.ENT_ITEM_RESOURCE
            } else {
                EnshuuInferenceClient.ENT_ITEM_EQUIP
            }
        }
        val key = BuiltInRegistries.ENTITY_TYPE.getKey(entity.type)
        return when (key.path) {
            "arrow", "spectral_arrow", "trident" -> EnshuuInferenceClient.ENT_ARROW
            "ender_pearl" -> EnshuuInferenceClient.ENT_ENDER_PEARL
            "splash_potion", "lingering_potion" -> EnshuuInferenceClient.ENT_POTION
            "snowball", "egg", "wind_charge", "fireball", "small_fireball", "tnt" ->
                EnshuuInferenceClient.ENT_THROWABLE
            else -> 0
        }
    }

    fun isResourceItem(stack: ItemStack?): Boolean {
        if (stack == null || stack.isEmpty) return false
        val key = BuiltInRegistries.ITEM.getKey(stack.item)
        return key.path in RESOURCE_ITEM_PATHS
    }

    fun classifyHeldItem(stack: ItemStack?): Int {
        if (stack == null || stack.isEmpty) return ITEM_NONE_OTHER
        val item = stack.item
        val path = BuiltInRegistries.ITEM.getKey(item).path

        return when {
            item is BowItem -> ITEM_BOW
            item is CrossbowItem -> ITEM_CROSSBOW
            item is FishingRodItem -> ITEM_FISHING_ROD
            item is ShieldItem -> ITEM_SHIELD
            item is BucketItem -> when {
                item.content == Fluids.WATER -> ITEM_WATER_BUCKET
                item.content == Fluids.LAVA -> ITEM_LAVA_BUCKET
                else -> ITEM_NONE_OTHER
            }
            item is PotionItem -> classifyPotion(stack)
            item is EnderpearlItem -> ITEM_ENDER_PEARL
            item is EggItem || item is SnowballItem || item is WindChargeItem || item is FireChargeItem ->
                ITEM_THROWABLE
            path == "tnt" || path == "flint_and_steel" || path == "mace" -> ITEM_TNT_SPECIAL
            item is BlockItem -> ITEM_BLOCK
            stack.has(DataComponents.FOOD) -> ITEM_FOOD
            path.endsWith("_sword") -> ITEM_SWORD
            path.endsWith("_axe") -> ITEM_AXE
            path.endsWith("_pickaxe") || path.endsWith("_shovel") || path.endsWith("_hoe") || path == "shears" ->
                ITEM_MINING_TOOL
            stack.get(DataComponents.EQUIPPABLE) != null -> ITEM_ARMOR_EQUIP
            else -> ITEM_NONE_OTHER
        }
    }

    private fun classifyPotion(stack: ItemStack): Int {
        val pc = stack.get(DataComponents.POTION_CONTENTS) ?: return ITEM_GOOD_POTION
        var anyEffect = false
        var allGood = true
        for (inst in pc.allEffects) {
            anyEffect = true
            if (!inst.effect.value().isBeneficial) {
                allGood = false
                break
            }
        }
        return if (anyEffect && !allGood) ITEM_BAD_POTION else ITEM_GOOD_POTION
    }

    /**
     * Computes normalized [0, 1] armor points directly from visible armor equipment slots,
     * since Minecraft does not sync Attributes.ARMOR for remote players.
     */
    fun computeArmorPoints(player: Player): Float {
        var total = 0.0
        total += slotArmor(player.getItemBySlot(EquipmentSlot.HEAD), EquipmentSlot.HEAD)
        total += slotArmor(player.getItemBySlot(EquipmentSlot.CHEST), EquipmentSlot.CHEST)
        total += slotArmor(player.getItemBySlot(EquipmentSlot.LEGS), EquipmentSlot.LEGS)
        total += slotArmor(player.getItemBySlot(EquipmentSlot.FEET), EquipmentSlot.FEET)
        return (total / 20.0).toFloat().coerceIn(0.0f, 1.0f)
    }

    private fun slotArmor(stack: ItemStack, slot: EquipmentSlot): Double {
        if (stack.isEmpty) return 0.0
        var sum = 0.0
        val mods = stack.get(DataComponents.ATTRIBUTE_MODIFIERS)
        if (mods != null) {
            for (entry in mods.modifiers()) {
                if (entry.attribute() == Attributes.ARMOR && entry.slot().test(slot)
                    && entry.modifier().operation() == AttributeModifier.Operation.ADD_VALUE
                ) {
                    sum += entry.modifier().amount()
                }
            }
        }
        if (sum == 0.0) {
            stack.forEachModifier(slot) { attr, mod ->
                if (attr == Attributes.ARMOR && mod.operation() == AttributeModifier.Operation.ADD_VALUE) {
                    sum += mod.amount()
                }
            }
        }
        return sum
    }

    private fun classifyBlockState(
        state: BlockState,
        isWater: Boolean,
        isLava: Boolean,
        hasCol: Boolean,
    ): Int {
        val block = state.block
        val path = BuiltInRegistries.BLOCK.getKey(block).path
        return classifyBlockType(block, isLava, isWater)
            ?: BLOCK_PATH_CLASSES[path]
            ?: classifyBlockShape(block, state, hasCol)
    }

    private fun classifyBlockType(block: Block, isLava: Boolean, isWater: Boolean): Int? = when {
        block is BedBlock -> BED
        block is ShulkerBoxBlock -> CHEST_STORAGE
        isLava -> LAVA
        isWater -> WATER
        block is LadderBlock || block is VineBlock || block is ScaffoldingBlock -> CLIMBABLE
        block is DoorBlock || block is TrapDoorBlock || block is FenceGateBlock -> DOOR_GATE_TRAPDOOR
        block is BasePressurePlateBlock -> PRESSURE_PLATE
        block is FenceBlock || block is WallBlock -> FENCE_WALL
        block is StairBlock -> STAIRS
        else -> null
    }

    private fun classifyBlockShape(block: Block, state: BlockState, hasCol: Boolean): Int {
        if (block is SlabBlock) {
            return when (state.getValue(SlabBlock.TYPE)) {
                SlabType.BOTTOM -> SLAB_BOTTOM
                SlabType.TOP -> SLAB_TOP
                else -> SOLID_FULL
            }
        }
        return if (state.isAir || !hasCol) AIR_NONE else SOLID_FULL
    }
}
