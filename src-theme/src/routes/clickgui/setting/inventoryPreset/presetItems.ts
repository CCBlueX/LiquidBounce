import type {PresetItem, PresetItemGroup} from "../../../../integration/types";

export const itemGroups: Record<PresetItemGroup, { name: string, item: string }> = {
    WEAPON: {name: "Weapon", item: "minecraft:netherite_sword"},
    SWORD: {name: "Sword", item: "minecraft:iron_sword"},
    KNOCKBACK: {name: "Knockback", item: "minecraft:stick"},
    SPEAR: {name: "Spear", item: "minecraft:iron_spear"},
    MACE: {name: "Mace", item: "minecraft:mace"},
    SHIELD: {name: "Shield", item: "minecraft:shield"},
    ROD: {name: "Fishing Rod", item: "minecraft:fishing_rod"},
    FOOD: {name: "Food", item: "minecraft:apple"},
    BLOCK: {name: "Blocks", item: "minecraft:stone_bricks"},
    AXE: {name: "Axe", item: "minecraft:iron_axe"},
    PICKAXE: {name: "Pickaxe", item: "minecraft:iron_pickaxe"},
    SHOVEL: {name: "Shovel", item: "minecraft:iron_shovel"},
    HOE: {name: "Hoe", item: "minecraft:iron_hoe"},
    POTION: {name: "Potions", item: "minecraft:splash_potion"},
    THROWABLE: {name: "Throwables", item: "minecraft:egg"},
    ARROWS: {name: "Arrows", item: "minecraft:arrow"},
};

export function itemValue(item: PresetItem) {
    return item.type === "SINGLE" ? item.item : item.type === "GROUP" ? item.group : item.type;
}

export function presetItem(value: string): PresetItem {
    return value in itemGroups ? {type: "GROUP", group: value as PresetItemGroup} : {type: "SINGLE", item: value};
}
