<script lang="ts">
    import type {
        InventoryPresetSetting,
        ModuleSetting,
        NamedItem,
        PresetItem,
        RegistryItem,
    } from "../../../../integration/types";
    import {createEventDispatcher, onMount} from "svelte";
    import {slide} from "svelte/transition";
    import {setItem} from "../../../../integration/persistent_storage";
    import {getRegistryItems} from "../../../../integration/rest";
    import ExpandArrow from "../common/ExpandArrow.svelte";
    import Switch from "../common/Switch.svelte";
    import Hotbar from "./Hotbar.svelte";
    import ItemList from "./ItemList.svelte";
    import Limit from "./Limit.svelte";

    export let setting: ModuleSetting;
    export let path: string;

    const cSetting = setting as InventoryPresetSetting;
    const limitsPath = `${path}.${cSetting.name}.Limits`;

    const dispatch = createEventDispatcher();

    let groups: Record<string, RegistryItem> = {};
    let choices: NamedItem[] = [];
    let selected: number | null = null;
    let limitsExpanded = localStorage.getItem(limitsPath) === "true";

    $: setItem(limitsPath, limitsExpanded.toString());

    onMount(async () => {
        groups = await getRegistryItems("item_group");
        const items = await getRegistryItems("item");
        choices = Object.entries({...groups, ...items}).map(([value, {name, icon}]) => ({value, name, icon}));
    });

    function handleChange() {
        setting = {...cSetting};
        dispatch("change");
    }

    function setSlot(index: number, items: PresetItem[]) {
        cSetting.value.hotbar[index] = items;
        handleChange();
    }

    function addLimit(items: PresetItem[]) {
        cSetting.value.limits = [...cSetting.value.limits, {count: 64, items}];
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
        {@const ignored = slot.some(item => item.type === "IGNORE")}
        <div class="nested-settings slot" in:slide={{duration: 150, axis: "y"}}
             out:slide={{duration: 120, axis: "y"}}>
            <div class="head expanded">
                <div class="name">{index === 0 ? "Offhand" : `Slot ${index}`}</div>
                <Switch name="Ignore" value={ignored}
                        on:change={() => setSlot(index, ignored ? [] : [{type: "IGNORE"}])}/>
            </div>

            {#if !ignored}
                {#key index}
                    <ItemList items={slot} {choices} {groups} on:change={e => setSlot(index, e.detail)}/>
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
                <Limit bind:limit {choices} {groups} on:change={handleChange} on:remove={() => removeLimit(index)}/>
            {/each}

            <ItemList items={[]} {choices} {groups} label="Add limit" on:change={e => addLimit(e.detail)}/>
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
