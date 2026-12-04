<script lang="ts">
    import type {InventoryPreset} from "../../../../integration/types";
    import {portal} from "../../../../integration/util";
    import {escapeLayer} from "../../../../integration/escape";
    import {createEventDispatcher} from "svelte";
    import {fly, scale} from "svelte/transition";
    import {backOut} from "svelte/easing";
    import {scaleFactor} from "../../clickgui_store";
    import RemovableItem from "../common/RemovableItem.svelte";
    import Hotbar from "./Hotbar.svelte";
    import Limit from "./Limit.svelte";
    import PresetTooltip from "./PresetTooltip.svelte";

    export let preset: InventoryPreset;

    const maxLimits = 50;

    const dispatch = createEventDispatcher();

    function close() {
        dispatch("close");
    }

    escapeLayer(close).setOpen(true);

    function addLimit() {
        if (preset.limits.length >= maxLimits) {
            return;
        }

        preset.limits = [...preset.limits, {count: 0, items: []}];
        dispatch("change");
    }

    function removeLimit(removed: number) {
        preset.limits = preset.limits.filter((_, idx) => idx !== removed);
        dispatch("change");
    }
</script>

<!-- svelte-ignore a11y-click-events-have-key-events -->
<!-- svelte-ignore a11y-no-static-element-interactions -->
<div class="modal" use:portal on:click={close} transition:fly={{duration: 200}}>
    <div class="container" on:click|stopPropagation transition:scale={{duration: 200, easing: backOut, start: 0.9}} style="transform: translateX(-50%) scale({$scaleFactor * 50}%)">
        <div class="title">
            <span>Preset editor</span>
        </div>

        <div class="hotbar">
            <div class="header muted">HOTBAR <PresetTooltip below text="Items that will be in the hotbar, each item has its own slot selected"/></div>

            <Hotbar bind:slots={preset.hotbar} on:change/>
        </div>

        <div class="limits">
            <div class="header">
                <span class="muted">LIMITS <PresetTooltip below text="Limits on items, items that exceed this limit will be thrown away"/></span>
                <span class="add-limit" class:disabled={preset.limits.length >= maxLimits} on:click={addLimit}>
                    CREATE A NEW LIMIT
                </span>
            </div>

            {#if preset.limits.length > 0}
                <div class="limit-list">
                    {#each preset.limits as limit, idx (limit)}
                        <RemovableItem on:remove={() => removeLimit(idx)}>
                            <Limit {limit} on:change/>
                        </RemovableItem>
                    {/each}
                </div>
            {/if}
        </div>
    </div>
</div>

<style lang="scss">
  @use "preset" as *;

  .modal {
    z-index: $editor-z-index;
    position: fixed;
    top: 0;
    left: 0;
    right: 0;
    bottom: 0;
    background-color: var(--clickgui-base-30-color);
    backdrop-filter: blur(5px);
    color: var(--clickgui-text-color);
  }

  .container {
    transform-origin: top;
    position: fixed;
    border-radius: 3px;
    width: 700px;
    min-width: 700px;
    box-shadow: 0 0 10px var(--clickgui-base-50-color);
    background-color: var(--clickgui-base-90-color);
    left: 50%;
    top: 20px;
  }

  .title {
    padding: 0 20px;
    height: 60px;
    position: relative;
    border-bottom: var(--accent-color) solid 1px;
    background-color: var(--clickgui-base-50-color);
    border-radius: 3px 3px 0 0;

    display: flex;
    align-items: center;

    & > span {
      font-weight: 500;
      letter-spacing: 1px;
      font-size: 16px;
    }
  }

  .hotbar {
    padding: 20px;
  }

  .limits {
    padding: 0 20px 20px;
  }

  .header {
    margin-bottom: 10px;
    font-size: 16px;
    font-weight: 600;
    text-transform: uppercase;
    display: flex;
    align-items: center;
  }

  .muted {
    color: color-mix(in srgb, var(--clickgui-text-dimmed-color) 60%, transparent);
  }

  .add-limit {
    background-color: var(--clickgui-button-background-color);
    padding: 2px;
    font-size: 8px;
    border-radius: 3px;
    cursor: pointer;
    transition: background-color 0.3s ease;
    margin-left: 10px;

    &:hover {
      background-color: color-mix(in srgb, var(--accent-color) 90%, black);
    }
  }

  .disabled {
    cursor: not-allowed;
    opacity: 0.3;
  }

  .limit-list {
    display: flex;
    flex-direction: column;
    gap: 10px;
    border-radius: 6px;
    outline: 1px solid color-mix(in srgb, color-mix(in srgb, var(--clickgui-text-color) 15%, black) 30%, transparent);
    padding: 5px;
    max-height: 300px;
    overflow-y: scroll;
  }

  .limit-list::-webkit-scrollbar {
    width: 2px;
  }
</style>
