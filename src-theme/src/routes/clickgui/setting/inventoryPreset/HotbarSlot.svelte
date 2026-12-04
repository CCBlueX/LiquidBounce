<script lang="ts">
    import type {PresetItem} from "../../../../integration/types";
    import {clickOutside} from "../../../../util/utils";
    import {escapeLayer} from "../../../../integration/escape";
    import {scale} from "svelte/transition";
    import ItemImage from "./ItemImage.svelte";
    import HotbarSlotPreference from "./HotbarSlotPreference.svelte";

    export let slot: PresetItem[];
    export let idx: number;

    let expanded = false;

    function handleClickOutside(event: MouseEvent) {
        if (!(event.target as HTMLElement).closest(".item-picker")) {
            expanded = false;
        }
    }

    const layer = escapeLayer(() => expanded = false);
    $: layer.setOpen(expanded);
</script>

<!-- svelte-ignore a11y-click-events-have-key-events -->
<!-- svelte-ignore a11y-no-static-element-interactions -->
<div class="wrapper">
    <div class="slot" class:active={expanded} on:click|preventDefault={() => expanded = !expanded}>
        <div class="preview-wrapper">
            <div class="preview" class:more={slot.length > 1}>
                {#if slot.length === 0}
                    <div class="image">
                        <img src="img/clickgui/icon-any.svg" alt="Any"/>
                    </div>
                {:else}
                    {#each slot.slice(0, 3) as item}
                        <div class="image">
                            <ItemImage {item}/>
                        </div>
                    {/each}

                    {#if slot.length > 3}
                        <div class="image counter">+{Math.min(9, slot.length - 3)}</div>
                    {/if}
                {/if}
            </div>
        </div>
    </div>

    {#if expanded}
        <div
                class="popup"
                transition:scale={{duration: 200, start: 0.9}}
                on:click|preventDefault
                use:clickOutside={handleClickOutside}
        >
            <HotbarSlotPreference bind:items={slot} on:change/>

            <div class="index">
                <span>{idx === 0 ? "Offhand" : idx}</span>
            </div>
        </div>
    {/if}
</div>

<style lang="scss">
  @use "preset" as *;

  .wrapper {
    position: relative;
  }

  .slot {
    @include item-background;
    position: relative;
    width: 48px;
    height: 48px;
    border-radius: 6px;
    cursor: pointer;
    display: flex;
    align-items: center;
    justify-content: center;
    transition: 0.3s all ease;
  }

  .active {
    outline: 1px solid var(--accent-color) !important;

    & > .preview-wrapper {
      filter: opacity(0.5);
    }
  }

  .preview-wrapper {
    width: 32px;
    height: 32px;
  }

  .preview {
    display: flex;
    justify-content: center;
    flex-wrap: wrap;
  }

  .image {
    display: flex;
    align-items: center;
    justify-content: center;

    & > img {
      width: 100%;
      height: 100%;
    }
  }

  .more > .image {
    flex: 0 0 50%;
  }

  .counter {
    font-size: 10px;
    font-weight: 600;
  }

  .popup {
    @include popup;
    left: 50%;
    top: 50%;
    cursor: auto;
    transform-origin: left top;
  }

  .index {
    position: absolute;
    font-size: 12px;
    font-weight: 500;
    left: 0;
    top: 0;
    padding: 0 5px;
    outline: 1px solid color-mix(in srgb, var(--clickgui-text-color) 15%, black);
    min-width: 20px;
    height: 20px;
    display: flex;
    align-items: center;
    justify-content: center;
    border-radius: 3px 0;
  }
</style>
