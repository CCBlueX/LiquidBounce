<script lang="ts">
    import type {PresetItem} from "../../../../integration/types";
    import {createEventDispatcher} from "svelte";
    import HotbarSlot from "./HotbarSlot.svelte";

    export let slots: PresetItem[][];

    let draggedIndex: number | null = null;

    const dispatch = createEventDispatcher();

    function handleChange() {
        slots = [...slots];
        dispatch("change");
    }

    function handleDragStart(event: DragEvent, index: number) {
        draggedIndex = index;
        event.dataTransfer?.setData("text/plain", "");
    }

    function handleDragOver(event: DragEvent, index: number) {
        event.preventDefault();
        if (draggedIndex === null || draggedIndex === index) return;

        [slots[draggedIndex], slots[index]] = [slots[index], slots[draggedIndex]];

        draggedIndex = index;
        dispatch("change");
    }

    function handleDragEnd() {
        draggedIndex = null;
    }
</script>

<!-- svelte-ignore a11y-no-static-element-interactions -->
<div class="hotbar" on:mouseup|capture={handleDragEnd}>
    {#each slots as slot, idx (idx)}
        <div
                class="draggable"
                draggable="true"
                class:dragging={idx === draggedIndex}
                on:dragstart={(e) => handleDragStart(e, idx)}
                on:dragover={(e) => handleDragOver(e, idx)}
                on:dragend={handleDragEnd}
        >
            <HotbarSlot bind:slot {idx} on:change={handleChange}/>
        </div>

        {#if idx === 0}
            <div class="divider"></div>
        {/if}
    {/each}
</div>

<style lang="scss">
  .draggable {
    cursor: grab;
    user-select: none;
  }

  .dragging {
    opacity: 0.5;
    cursor: grabbing;
  }

  .hotbar {
    width: 100%;
    display: flex;
    justify-content: space-between;
    position: relative;
  }

  .divider {
    width: 2px;
    position: relative;
  }

  .divider::after {
    content: '';
    position: absolute;
    background-color: color-mix(in srgb, var(--clickgui-text-color) 15%, black);
    left: 0;
    top: 7px;
    bottom: 7px;
    right: 0;
  }
</style>
