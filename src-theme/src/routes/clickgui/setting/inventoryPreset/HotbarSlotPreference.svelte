<script lang="ts">
    import type {PresetItem} from "../../../../integration/types";
    import {createEventDispatcher} from "svelte";
    import ItemList from "./ItemList.svelte";

    export let items: PresetItem[];

    const dispatch = createEventDispatcher();

    let preference = items.length === 0 ? "Any" : items[0].type === "IGNORE" ? "Ignore" : "Items";

    function setPreference(name: string) {
        if (name === preference) {
            return;
        }

        preference = name;
        items = name === "Ignore" ? [{type: "IGNORE"}] : [];
        dispatch("change");
    }
</script>

<div class="wrapper">
    <div class="title">
        <span>Preference</span>
    </div>

    <div class="preferences">
        {#each ["Any", "Ignore", "Items"] as name}
            <button class:active={name === preference} on:click={() => setPreference(name)}>{name}</button>
        {/each}
    </div>

    {#if preference === "Items"}
        <ItemList bind:items inHotbarSlot on:change/>
    {/if}
</div>

<style lang="scss">
  @use "preset" as *;

  .wrapper {
    position: relative;
    height: 100%;
  }

  .title {
    @include popup-title;
  }

  .preferences {
    margin-top: 20px;
    display: flex;
    gap: 2px;
    outline: 1px solid color-mix(in srgb, var(--accent-color) 30%, transparent);
    border-radius: 3px;
    padding: 2px;

    & > button {
      width: 100%;
      border: none;
      background-color: var(--clickgui-base-30-color);
      color: var(--clickgui-text-dimmed-color);
      height: 25px;
      border-radius: 3px;
      cursor: pointer;
      transition: background-color 0.3s ease;

      &:hover {
        color: var(--clickgui-text-color);
      }

      &.active {
        background-color: color-mix(in srgb, var(--accent-color) 20%, transparent);
        color: var(--accent-color);
      }
    }
  }
</style>
