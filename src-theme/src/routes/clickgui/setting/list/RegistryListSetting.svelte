<script lang="ts">
    import type {ModuleSetting, NamedItem, RegistryListSetting} from "../../../../integration/types";
    import GenericListSetting from "./GenericListSetting.svelte";
    import {onMount} from "svelte";
    import {getRegistryItems, itemTextureUrl} from "../../../../integration/rest";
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
    }));

    onMount(async () => {
        registryItems = Object.entries(await getRegistryItems(cSetting.registry))
            .map(([identifier, item]) => ({
                value: identifier,
                name: item.name,
                icon: item.icon
            }))
            .sort((a, b) => a.value.localeCompare(b.value));
    });
</script>

<GenericListSetting {path} bind:setting={setting} items={[...groups, ...registryItems]}
                    sortable={cSetting.valueType === "REGISTRY_MUTABLE_LIST"} on:change />
