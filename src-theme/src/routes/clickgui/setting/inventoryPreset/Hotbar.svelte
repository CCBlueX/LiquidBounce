<script lang="ts">
    import type {NamedItem, PresetSlot} from "../../../../integration/types";
    import {itemTextureUrl} from "../../../../integration/rest";

    export let slots: PresetSlot[];
    export let groups: NamedItem[];
    export let selected: number | null;
</script>

<div class="hotbar">
    {#each slots as slot, index}
        {@const first = slot.items[0]}
        {@const group = groups.find(group => group.value === first)}
        <button class="slot" class:selected={index === selected}
                on:click={() => selected = selected === index ? null : index}>
            {#if slot.ignored}
                <img class="ignore" src="img/menu/icon-lock.svg" alt="Ignore"/>
            {:else if group}
                <img class="group" src={group.icon} alt={group.name}/>
            {:else if first}
                <img src={itemTextureUrl(first)} alt={first}/>
            {/if}
        </button>
    {/each}
</div>

<style lang="scss">
  .hotbar {
    display: flex;
    justify-content: space-between;
  }

  .slot {
    width: 20px;
    height: 20px;
    padding: 2px;
    border: none;
    border-radius: 3px;
    outline: 1px solid var(--clickgui-grid-color);
    outline-offset: -1px;
    background-color: transparent;
    cursor: pointer;

    &:first-child {
      margin-right: 6px;
    }

    &.selected {
      outline-color: var(--accent-color);
    }

    img {
      display: block;
      width: 100%;
      height: 100%;
    }
  }

  .group {
    filter: grayscale(1) brightness(1.5);
  }

  .ignore {
    opacity: 0.5;
  }
</style>
