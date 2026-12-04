<script lang="ts">
    import {createEventDispatcher} from "svelte";
    import {SortableList} from "@jhubbardsf/svelte-sortablejs";
    import VirtualList from "./VirtualList.svelte";
    import DraggableItem from "../common/DraggableItem.svelte";
    import type {NamedItem} from "../../../../integration/types.ts";
    import {escapeLayer} from "../../../../integration/escape";

    export let items: NamedItem[];
    export let selected: string[] = [];
    export let sortable = false;

    const dispatch = createEventDispatcher<{ sort: string[] }>();

    let searchQuery = "";
    let sortableRenderKey = 0;

    $: queryParts = searchQuery.toLowerCase().match(/\S+/g) ?? [];
    $: matchingItems = items.filter(item => {
        const name = item.name.toLowerCase();
        return queryParts.every(part => name.includes(part));
    });
    $: sortableItems = sortable
        ? selected.flatMap(value => items.find(item => item.value === value) ?? [])
        : [];
    $: renderedItems = [
        ...(sortable ? [] : matchingItems.filter(item => selected.includes(item.value))),
        ...matchingItems.filter(item => !selected.includes(item.value)),
    ];

    const layer = escapeLayer(() => searchQuery = "");
    $: layer.setOpen(searchQuery !== "");

    function handleSort(e: { oldIndex?: number, newIndex?: number }) {
        if (e.oldIndex === undefined || e.newIndex === undefined) {
            return;
        }

        const sorted = sortableItems.map(item => item.value);
        sorted.splice(e.newIndex, 0, ...sorted.splice(e.oldIndex, 1));
        sortableRenderKey++;
        dispatch("sort", sorted);
    }
</script>

<div class="list-item-list">
    <input type="text" placeholder="Search" class="search-input" bind:value={searchQuery} spellcheck="false">
    {#key sortableRenderKey}
        <SortableList class="" forceFallback={true} fallbackOnBody={true} fallbackTolerance={3} animation={150}
                      onEnd={handleSort}>
            {#each sortableItems as item (item.value)}
                <DraggableItem>
                    <slot item={item} />
                </DraggableItem>
            {/each}
        </SortableList>
    {/key}
    <div class="results" class:sortable>
        <VirtualList items={renderedItems} let:item>
            <slot item={item} />
        </VirtualList>
    </div>
</div>

<style lang="scss">
  .results {
    height: 200px;
    overflow-y: auto;
    overflow-x: hidden;
    min-height: 100px;
    max-height: 500px;
    position: relative;

    &.sortable {
      padding-left: 15px;
    }
  }

  .search-input {
    width: 100%;
    border: none;
    border-bottom: solid 1px var(--accent-color);
    font-family: "Inter", sans-serif;
    font-size: 12px;
    padding: 5px;
    color: var(--clickgui-text-color);
    margin-bottom: 5px;
    background-color: var(--clickgui-input-background-color);
  }
</style>
