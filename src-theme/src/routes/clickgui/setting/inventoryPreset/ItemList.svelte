<script lang="ts">
    import type {PresetItem} from "../../../../integration/types";
    import {createEventDispatcher} from "svelte";
    import {scale} from "svelte/transition";
    import {portal} from "../../../../integration/util";
    import {escapeLayer} from "../../../../integration/escape";
    import {clickOutside} from "../../../../util/utils";
    import {scaleFactor} from "../../clickgui_store";
    import ItemImage from "./ItemImage.svelte";
    import ItemPicker from "./ItemPicker.svelte";

    export let items: PresetItem[];
    export let inHotbarSlot = false;

    const dispatch = createEventDispatcher();

    let expanded = false;
    let addButton: HTMLElement;
    let pickerPosition = {top: 0, left: 0};

    function updatePickerPosition() {
        if (!expanded) {
            return;
        }

        const bounds = addButton.getBoundingClientRect();
        pickerPosition = {
            top: bounds.bottom + window.scrollY + 15,
            left: bounds.left + window.scrollX + bounds.width / 2
        };
    }

    function toggleExpanded() {
        expanded = !expanded;
        updatePickerPosition();
    }

    function addItem(item: PresetItem) {
        if (!items.some(existing => JSON.stringify(existing) === JSON.stringify(item))) {
            items = [...items, item];
            dispatch("change");
        }
    }

    function removeItem(removed: number) {
        items = items.filter((_, idx) => idx !== removed);
        dispatch("change");
    }

    $: singleItems = items.flatMap(item => item.type === "SINGLE" ? [item.item] : []);

    const layer = escapeLayer(() => expanded = false);
    $: layer.setOpen(expanded);
</script>

<svelte:window on:resize={updatePickerPosition}/>
<!-- svelte-ignore a11y-click-events-have-key-events -->
<!-- svelte-ignore a11y-no-static-element-interactions -->
<!-- svelte-ignore a11y-no-noninteractive-element-interactions -->
<div class="item-list" class:in-hotbar-slot={inHotbarSlot}>
    <div class="items">
        <div class="item add" bind:this={addButton} on:click={toggleExpanded}>
            <img src="img/menu/icon-plus-circle.svg" alt="Add">
        </div>

        {#if expanded}
            <div
                    class="item-picker"
                    style="transform: translateX(-50%) scale({$scaleFactor * 50}%); top: {pickerPosition.top}px; left: {pickerPosition.left}px"
                    transition:scale|global={{duration: 200, start: 0.9}}
                    use:clickOutside={() => expanded = false}
                    use:portal
            >
                <ItemPicker excluded={singleItems} on:select={e => addItem(e.detail)}/>
            </div>
        {/if}

        {#each items as item, idx}
            <div class="item chosen" on:click={() => removeItem(idx)}>
                <div class="image">
                    <ItemImage {item}/>
                </div>
            </div>
        {/each}
    </div>
</div>

<style lang="scss">
  @use "preset" as *;

  .item-picker {
    @include popup;
    height: 450px;
    transform-origin: top;
  }

  .item-list {
    width: 309px;
    max-height: 70px;
    border-radius: 6px;
    overflow-y: scroll;
    flex-shrink: 0;
    background-color: var(--clickgui-base-85-color);
    outline: 1px solid color-mix(in srgb, var(--clickgui-text-color) 15%, black);

    &.in-hotbar-slot {
      margin-top: 15px;
      width: 100%;
      max-height: 335px;
      outline-color: color-mix(in srgb, var(--accent-color) 30%, transparent);
    }
  }

  .item-list::-webkit-scrollbar {
    width: 2px;
  }

  .items {
    display: flex;
    gap: 9px;
    padding: 5px;
    flex-wrap: wrap;
  }

  .item {
    width: 25px;
    height: 25px;
    border-radius: 3px;
    display: flex;
    align-items: center;
    justify-content: center;
    cursor: pointer;
    transition: background-color 0.3s ease;
  }

  .chosen {
    @include item-background;

    &:hover {
      background-color: color-mix(in srgb, var(--menu-error-color) 70%, black);
    }

    & > .image {
      width: 16px;
      height: 16px;
    }
  }

  .add {
    background-color: var(--clickgui-button-background-color);

    &:hover {
      background-color: color-mix(in srgb, var(--accent-color) 90%, black);
    }

    & > img {
      width: 16px;
      height: 16px;
    }
  }
</style>
