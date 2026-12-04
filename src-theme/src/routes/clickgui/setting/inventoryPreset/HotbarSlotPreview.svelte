<script lang="ts">
    import type {PresetItem} from "../../../../integration/types";
    import {onDestroy} from "svelte";
    import ItemImage from "./ItemImage.svelte";

    export let slot: PresetItem[];

    let index = 0;
    let timer: ReturnType<typeof setInterval> | undefined;

    function cycle(length: number) {
        clearInterval(timer);
        timer = length > 1 ? setInterval(() => index++, 1000) : undefined;
    }

    $: cycle(slot.length);

    onDestroy(() => clearInterval(timer));
</script>

<div class="slot">
    {#if slot.length > 0}
        <div class="image">
            <ItemImage item={slot[index % slot.length]}/>
        </div>
    {/if}
</div>

<style lang="scss">
  .slot {
    width: 20px;
    height: 20px;
    outline: 1px solid color-mix(in srgb, var(--clickgui-text-color) 10%, black);
    border-radius: 3px;
    display: flex;
    justify-content: center;
    align-content: center;
    align-items: center;
  }

  .image {
    width: 16px;
    height: 16px;
  }
</style>
