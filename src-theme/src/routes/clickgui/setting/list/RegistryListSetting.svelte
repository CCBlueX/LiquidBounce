<script lang="ts">
    import type {ModuleSetting, NamedItem, RegistryListSetting} from "../../../../integration/types";
    import GenericListSetting from "./GenericListSetting.svelte";
    import {onMount} from "svelte";
    import {getRegistryGroups, getRegistryItems, itemTextureUrl} from "../../../../integration/rest";
    import {convertToSpacedString, spaceSeperatedNames} from "../../../../theme/theme_config";

    export let setting: ModuleSetting;
    export let path: string;

    const cSetting = setting as RegistryListSetting;
    let registryItems: NamedItem[] = [];

    $: groups = (cSetting.groups ?? []).map(group => ({
        value: group.value,
        name: $spaceSeperatedNames ? convertToSpacedString(group.name) : group.name,
        icon: itemTextureUrl(group.icon),
        group: true,
        declared: true,
        members: registryItems.find(item => item.value === group.value)?.members,
    }));
    $: items = [...groups, ...registryItems.filter(item => !groups.some(group => group.value === item.value))];

    onMount(async () => {
        const [registry, relations] = await Promise.all([
            getRegistryItems(cSetting.registry),
            getRegistryGroups(cSetting.registry),
        ]);
        const groupOf = (id: string): string | undefined => {
            const relation = relations[id];

            return relation?.relation === "parent"
                ? groupOf(relation.relative) ?? relation.relative
                : relation?.relative;
        };
        const entries = Object.entries(registry)
            .map(([value, {name, icon}]) => ({value, name, icon}))
            .sort((a, b) => a.value.localeCompare(b.value));
        const parents = new Set(entries.map(entry => groupOf(entry.value)));
        const members = new Map<string, NamedItem[]>();
        const ungrouped: NamedItem[] = [];

        for (const entry of entries) {
            const group = groupOf(entry.value) ?? (parents.has(entry.value) ? entry.value : undefined);

            if (group === undefined) {
                ungrouped.push(entry);
            } else {
                members.set(group, [...(members.get(group) ?? []), entry]);
            }
        }

        registryItems = [
            ...[...members].map(([group, members]) => ({
                value: `#${group}`,
                name: registry[group]?.name ?? group.replace(/^.*:/, "").split("_")
                    .map(word => word[0].toUpperCase() + word.slice(1)).join(" "),
                icon: registry[group]?.icon ?? members[0].icon,
                group: true,
                members,
            })).sort((a, b) => a.name.localeCompare(b.name)),
            ...ungrouped,
        ];
    });
</script>

<GenericListSetting {path} bind:setting={setting} {items}
                    sortable={cSetting.valueType === "REGISTRY_MUTABLE_LIST"} on:change />
