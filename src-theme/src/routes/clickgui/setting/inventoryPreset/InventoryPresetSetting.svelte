<script lang="ts">
    import type {InventoryPresetSetting, ModuleSetting} from "../../../../integration/types";
    import {convertToSpacedString, spaceSeperatedNames} from "../../../../theme/theme_config";
    import {createEventDispatcher} from "svelte";
    import HotbarSlotPreview from "./HotbarSlotPreview.svelte";
    import PresetEditor from "./PresetEditor.svelte";

    export let setting: ModuleSetting;

    const cSetting = setting as InventoryPresetSetting;

    const dispatch = createEventDispatcher();

    let editing = false;

    function handleChange() {
        setting = {...cSetting};
        dispatch("change");
    }
</script>

<!-- svelte-ignore a11y-click-events-have-key-events -->
<!-- svelte-ignore a11y-no-static-element-interactions -->
<div class="setting">
    <div class="head">
        <span class="name">{$spaceSeperatedNames ? convertToSpacedString(cSetting.name) : cSetting.name}</span>
    </div>

    <div class="hotbar" on:click={() => editing = true}>
        {#each cSetting.value.hotbar as slot, idx (idx)}
            <HotbarSlotPreview {slot}/>
        {/each}
    </div>
</div>

{#if editing}
    <PresetEditor
            bind:preset={cSetting.value}
            on:close={() => editing = false}
            on:change={handleChange}
    />
{/if}

<style lang="scss">
  .setting {
    padding: 7px 0;
  }

  .head {
    margin-bottom: 10px;
  }

  .name {
    color: var(--clickgui-text-color);
    font-size: 12px;
    font-weight: 600;
  }

  .hotbar {
    margin-bottom: 5px;
    display: flex;
    justify-content: space-between;
    cursor: pointer;
  }
</style>
