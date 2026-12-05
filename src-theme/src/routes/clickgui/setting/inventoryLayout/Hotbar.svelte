<script lang="ts">
    import type {NamedItem, LayoutSlot} from "../../../../integration/types";
    import {itemTextureUrl} from "../../../../integration/rest";
    import Swatch from "../common/Swatch.svelte";

    export let slots: LayoutSlot[];
    export let groups: NamedItem[];
    export let selected: number | null;
</script>

<div class="hotbar">
    {#each slots as slot, index}
        {@const first = slot.items[0]}
        {@const group = groups.find(group => group.value === first)}
        <Swatch name={index === 0 ? "Offhand" : `Slot ${index}`} selected={index === selected}
                icon={slot.ignored ? "img/menu/icon-lock.svg" : group?.icon ?? (first && itemTextureUrl(first))}
                grayscale={!slot.ignored && group !== undefined} dimmed={slot.ignored}
                on:click={() => selected = selected === index ? null : index}/>
    {/each}
</div>

<style lang="scss">
  .hotbar {
    display: flex;
    justify-content: space-between;

    > :global(:first-child) {
      margin-right: 6px;
    }
  }
</style>
