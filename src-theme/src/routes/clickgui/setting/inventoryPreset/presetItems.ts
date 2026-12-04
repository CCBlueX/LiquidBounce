import type {PresetItem} from "../../../../integration/types";

export function itemValue(item: PresetItem) {
    return item.type === "SINGLE" ? item.item : item.type === "GROUP" ? item.group : item.type;
}
