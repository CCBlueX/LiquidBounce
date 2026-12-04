<script lang="ts">
    import type {PresetItem, PresetItemGroup} from "../../../../integration/types";
    import {convertToSpacedString, spaceSeperatedNames} from "../../../../theme/theme_config";
    import {createEventDispatcher, onMount} from "svelte";
    import {REST_BASE} from "../../../../integration/host";
    import {getRegistryItems, setTyping} from "../../../../integration/rest";
    import VirtualList from "../list/VirtualList.svelte";
    import ItemImage from "./ItemImage.svelte";
    import PresetTooltip from "./PresetTooltip.svelte";
    import {itemGroups} from "./itemGroups";

    export let excluded: string[];

    const dispatch = createEventDispatcher<{ select: PresetItem }>();

    const commonItems = [
        "shield", "ender_pearl", "arrow", "bow", "crossbow", "fishing_rod", "golden_apple",
        "enchanted_golden_apple", "water_bucket", "lava_bucket", "flint_and_steel", "shears"
    ].map((name): PresetItem => ({type: "SINGLE", item: `minecraft:${name}`}));

    const groups = Object.entries(itemGroups).map(([group, {name}]) => ({
        item: {type: "GROUP", group: group as PresetItemGroup} satisfies PresetItem,
        name
    }));

    let items: { name: string, identifier: string }[] = [];
    let searchQuery = "";

    $: query = searchQuery.toLowerCase();
    $: renderedItems = items.filter(item =>
        item.identifier !== "minecraft:air"
        && !excluded.includes(item.identifier)
        && (item.name.toLowerCase().includes(query) || item.identifier.includes(query))
    );

    function select(item: PresetItem) {
        dispatch("select", item);
    }

    onMount(async () => {
        const registryItems = await getRegistryItems("item");

        items = Object.entries(registryItems)
            .map(([identifier, item]) => ({name: item.name, identifier}))
            .sort((a, b) => a.identifier.localeCompare(b.identifier));
    });
</script>

<!-- svelte-ignore a11y-click-events-have-key-events -->
<!-- svelte-ignore a11y-no-static-element-interactions -->
<div class="item-picker">
    <div class="title">
        <span>{searchQuery === "" ? "Select Items" : "Search"}</span>
    </div>

    {#if searchQuery === ""}
        <div>
            <span class="section-title">Quick Select</span>
            <div class="common-items">
                {#each commonItems as item}
                    <div class="common-item" on:click={() => select(item)}>
                        <div class="image">
                            <ItemImage {item}/>
                        </div>
                    </div>
                {/each}
            </div>
        </div>
    {/if}

    <div>
        <span class="section-title">Specific Items</span>
        <div class="search">
            <input
                    type="text"
                    placeholder="Search items..."
                    class="search-input"
                    bind:value={searchQuery}
                    on:focusin={async () => await setTyping(true)}
                    on:focusout={async () => await setTyping(false)}
                    spellcheck="false">
            <div class="search-icon">
                <img src="img/menu/icon-search.svg" alt="Search"/>
            </div>
        </div>
    </div>

    {#if searchQuery === ""}
        <div>
            <span class="section-title">Item Groups <PresetTooltip text="These are common items that may be of different types but perform the same function. The sorting goes from best to worst."/></span>
            <div class="groups">
                <VirtualList items={groups} let:item={group}>
                    <div class="group" on:click={() => select(group.item)}>
                        <div class="image">
                            <ItemImage item={group.item}/>
                        </div>
                        <span>{$spaceSeperatedNames ? convertToSpacedString(group.name) : group.name}</span>
                    </div>
                </VirtualList>
            </div>
        </div>
    {:else if renderedItems.length > 0}
        <div class="results">
            <VirtualList items={renderedItems} let:item>
                <div class="result" on:click={() => select({type: "SINGLE", item: item.identifier})}>
                    <div class="icon">
                        <img src="{REST_BASE}/api/v1/client/resource/itemTexture?id={item.identifier}" alt={item.identifier}/>
                    </div>

                    <span class="name">{item.name}</span>
                </div>
            </VirtualList>
        </div>
    {:else}
        <span class="section-title">No Results</span>
    {/if}
</div>

<style lang="scss">
  @use "preset" as *;

  .item-picker {
    display: flex;
    flex-direction: column;
    gap: 20px;
    height: 100%;
  }

  .title {
    @include popup-title;
  }

  .section-title {
    font-size: 12px;
    color: color-mix(in srgb, var(--clickgui-text-dimmed-color) 60%, transparent);
    font-weight: 600;
    margin-left: 5px;
    text-transform: uppercase;
  }

  .common-items {
    margin-top: 8px;
    display: flex;
    gap: 8px;
    justify-content: space-between;
    flex-wrap: wrap;
  }

  .common-item {
    @include item-background;
    border-radius: 3px;
    width: 28px;
    height: 28px;
    display: flex;
    align-items: center;
    justify-content: center;
    cursor: pointer;

    & > .image {
      width: 20px;
      height: 20px;
    }
  }

  .search {
    margin-top: 5px;
    position: relative;
  }

  .search-input {
    width: 100%;
    height: 35px;
    border-radius: 3px;
    border: none;
    background: transparent;
    padding-left: 35px;
    outline: solid 1px color-mix(in srgb, var(--clickgui-text-color) 10%, black);
    color: var(--clickgui-text-color);
  }

  .search-icon {
    position: absolute;
    left: 0;
    top: 0;
    width: 35px;
    height: 35px;
    display: flex;
    align-items: center;
    justify-content: center;

    & > img {
      width: 16px;
      height: 16px;
      opacity: 0.5;
    }
  }

  .groups {
    height: 170px;
    overflow-y: auto;
    overflow-x: hidden;
  }

  .group {
    display: flex;
    width: 100%;
    height: 40px;
    align-items: center;
    gap: 10px;
    cursor: pointer;

    & > .image {
      transition: opacity 0.3s ease;
      width: 25px;
      height: 25px;
      opacity: 0.6;
    }

    & > span {
      color: var(--clickgui-text-dimmed-color);
      display: flex;
      font-size: 15px;
      transition: color 0.3s ease;
    }

    &:hover {
      & > .image {
        opacity: 1;
      }

      & > span {
        color: var(--clickgui-text-color);
      }
    }
  }

  .results {
    height: 100%;
    overflow-y: auto;
    overflow-x: hidden;
  }

  .result {
    display: flex;
    height: 40px;
    align-items: center;
    gap: 10px;
    position: relative;
    cursor: pointer;

    & > .icon {
      transition: background-color 0.3s ease;
      background-color: var(--clickgui-base-85-color);
      border: 1px solid color-mix(in srgb, var(--clickgui-text-color) 15%, black);
      border-radius: 3px;
      min-width: 30px;
      min-height: 30px;
      display: flex;
      align-items: center;
      justify-content: center;

      & > img {
        width: 20px;
        height: 20px;
      }
    }

    &:hover {
      .name {
        color: var(--clickgui-text-color);
      }

      & > .icon {
        background-color: color-mix(in srgb, var(--clickgui-text-color) 20%, black);
      }
    }
  }

  .name {
    transition: color 0.3s ease;
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
    color: var(--clickgui-text-dimmed-color);
  }
</style>
