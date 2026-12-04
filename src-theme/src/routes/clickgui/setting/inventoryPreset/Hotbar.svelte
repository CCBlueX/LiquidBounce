<script lang="ts">
    import type {PresetItem} from "../../../../integration/types";
    import {itemTextureUrl} from "../../../../integration/rest";
    import {itemGroups} from "./presetItems";

    export let slots: PresetItem[][];
    export let selected: number | null;
</script>

<div class="hotbar">
    {#each slots as slot, index}
        {@const item = slot.find(item => item.type === "IGNORE") ?? slot[0]}
        <button class="slot" class:selected={index === selected}
                on:click={() => selected = selected === index ? null : index}>
            {#if item?.type === "SINGLE"}
                <img src={itemTextureUrl(item.item)} alt={item.item}/>
            {:else if item?.type === "GROUP"}
                <img class="group" src={itemTextureUrl(itemGroups[item.group].item)} alt={item.group}/>
            {:else if item}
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
