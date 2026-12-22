<script lang="ts">
    import type {InventoryLayoutSetting, ModuleSetting, NamedItem, LayoutSlot} from "../../../../integration/types";
    import {createEventDispatcher, onMount} from "svelte";
    import {slide} from "svelte/transition";
    import {setItem} from "../../../../integration/persistent_storage";
    import {getRegistryItems, itemTextureUrl} from "../../../../integration/rest";
    import {convertToSpacedString, spaceSeperatedNames} from "../../../../theme/theme_config";
    import ExpandArrow from "../common/ExpandArrow.svelte";
    import SettingButton from "../common/SettingButton.svelte";
    import Switch from "../common/Switch.svelte";
    import Hotbar from "./Hotbar.svelte";
    import SearchableList from "../list/SearchableList.svelte";
    import Limit from "./Limit.svelte";

    export let setting: ModuleSetting;
    export let path: string;

    const cSetting = setting as InventoryLayoutSetting;
    const limitsPath = `${path}.${cSetting.name}.Limits`;

    const dispatch = createEventDispatcher();

    let items: NamedItem[] = [];
    let selected: number | null = null;
    let limitsExpanded = localStorage.getItem(limitsPath) === "true";

    $: setItem(limitsPath, limitsExpanded.toString());
    $: groups = cSetting.groups.map(group => ({
        value: group.value,
        name: $spaceSeperatedNames ? convertToSpacedString(group.name) : group.name,
        icon: itemTextureUrl(group.icon),
        group: true,
    }));
    $: choices = [...groups, ...items];

    onMount(async () => {
        items = Object.entries(await getRegistryItems("item"))
            .map(([value, {name, icon}]) => ({value, name, icon}))
            .sort((a, b) => a.value.localeCompare(b.value));
    });

    function handleChange() {
        setting = {...cSetting};
        dispatch("change");
    }

    function setSlot(index: number, slot: LayoutSlot) {
        cSetting.value.hotbar[index] = slot;
        handleChange();
    }

    function addLimit() {
        cSetting.value.limits = [...cSetting.value.limits, {count: 64, items: []}];
        handleChange();
    }

    function removeLimit(index: number) {
        cSetting.value.limits = cSetting.value.limits.filter((_, i) => i !== index);
        handleChange();
    }
</script>

<div class="setting">
    <div class="head expanded">
        <div class="title">Hotbar</div>
    </div>

    <Hotbar slots={cSetting.value.hotbar} {groups} bind:selected/>

    {#if selected !== null}
        {@const index = selected}
        {@const slot = cSetting.value.hotbar[index]}
        <div class="nested-settings slot" in:slide={{duration: 150, axis: "y"}}
             out:slide={{duration: 120, axis: "y"}}>
            <div class="head expanded">
                <div class="name">{index === 0 ? "Offhand" : `Slot ${index}`}</div>
                <Switch name="Ignore" value={slot.ignored}
                        on:change={() => setSlot(index, {...slot, ignored: !slot.ignored})}/>
            </div>

            {#if !slot.ignored}
                {#key index}
                    <SearchableList items={choices} selected={slot.items} sortable
                                    on:change={e => setSlot(index, {...slot, items: e.detail})}/>
                {/key}
            {/if}
        </div>
    {/if}
</div>

<div class="setting">
    <!-- svelte-ignore a11y-no-static-element-interactions -->
    <div class="head" class:expanded={limitsExpanded}
         on:contextmenu|preventDefault={() => limitsExpanded = !limitsExpanded}>
        <div class="title">Limits</div>
        <ExpandArrow bind:expanded={limitsExpanded}/>
    </div>

    {#if limitsExpanded}
        <div class="nested-settings">
            {#each cSetting.value.limits as limit, index (limit)}
                <Limit bind:limit {choices} on:change={handleChange} on:remove={() => removeLimit(index)}/>
            {/each}

            <SettingButton value="Add limit" on:click={addLimit}/>
        </div>
    {/if}
</div>

<style lang="scss">
  .setting {
    padding: 7px 0;
  }

  .head {
    display: flex;
    justify-content: space-between;
    transition: ease margin-bottom .2s;

    &.expanded {
      margin-bottom: 10px;
    }
  }

  .title {
    color: var(--clickgui-text-color);
    font-size: 12px;
    font-weight: 600;
  }

  .name {
    color: var(--clickgui-text-color);
    font-size: 12px;
    font-weight: 500;
  }

  .nested-settings {
    border-left: solid 2px var(--clickgui-setting-group-border-color);
    padding-left: 7px;
  }

  .slot {
    margin-top: 10px;
  }
</style>
