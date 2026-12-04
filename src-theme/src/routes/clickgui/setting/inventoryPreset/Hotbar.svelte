<script lang="ts">
    import type {PresetItem, RegistryItem} from "../../../../integration/types";
    import {itemTextureUrl} from "../../../../integration/rest";

    export let slots: PresetItem[][];
    export let groups: Record<string, RegistryItem>;
    export let selected: number | null;
</script>

<div class="hotbar">
    {#each slots as slot, index}
        {@const item = slot.find(item => item.type === "IGNORE") ?? slot[0]}
        {@const group = item?.type === "GROUP" ? groups[item.group] : undefined}
        <button class="slot" class:selected={index === selected}
                on:click={() => selected = selected === index ? null : index}>
            {#if item?.type === "SINGLE"}
                <img src={itemTextureUrl(item.item)} alt={item.item}/>
            {:else if group}
                <img class="group" src={group.icon} alt={group.name}/>
            {:else if item?.type === "IGNORE"}
                <img class="ignore" src="img/menu/icon-lock.svg" alt="Ignore"/>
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
