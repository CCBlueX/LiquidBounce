import type {PresetItemGroup} from "../../../../integration/types";

export const itemGroups: Record<PresetItemGroup, { name: string, icon: string }> = {
    WEAPON: {name: "Weapon", icon: "icon-sword.png"},
    SWORD: {name: "Sword", icon: "icon-sword.png"},
    KNOCKBACK: {name: "Knockback", icon: "icon-sword.png"},
    SPEAR: {name: "Spear", icon: "icon-spear.svg"},
    MACE: {name: "Mace", icon: "icon-mace.svg"},
    SHIELD: {name: "Shield", icon: "icon-shield.svg"},
    ROD: {name: "Fishing Rod", icon: "icon-rod.svg"},
    FOOD: {name: "Food", icon: "icon-food.png"},
    BLOCK: {name: "Blocks", icon: "icon-blocks.png"},
    AXE: {name: "Axe", icon: "icon-axe.png"},
    PICKAXE: {name: "Pickaxe", icon: "icon-pickaxe.png"},
    SHOVEL: {name: "Shovel", icon: "icon-shovel.png"},
    HOE: {name: "Hoe", icon: "icon-hoe.png"},
    POTION: {name: "Potions", icon: "icon-potion.png"},
    THROWABLE: {name: "Throwables", icon: "icon-egg.png"},
    ARROWS: {name: "Arrows", icon: "icon-arrow.png"},
};
