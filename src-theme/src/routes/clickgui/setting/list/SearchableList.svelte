<script lang="ts">
    import {createEventDispatcher} from "svelte";
    import {SortableList} from "@jhubbardsf/svelte-sortablejs";
    import VirtualList from "./VirtualList.svelte";
    import ListGroup from "./ListGroup.svelte";
    import ListItem from "./ListItem.svelte";
    import DraggableItem from "../common/DraggableItem.svelte";
    import type {NamedItem} from "../../../../integration/types.ts";
    import {escapeLayer} from "../../../../integration/escape";

    export let items: NamedItem[];
    export let selected: string[] = [];
    export let sortable = false;

    const dispatch = createEventDispatcher<{ change: string[] }>();

    let searchQuery = "";
    let sortableRenderKey = 0;
    let expanded: string[] = [];

    $: queryParts = searchQuery.toLowerCase().match(/\S+/g) ?? [];
    $: rowByValue = new Map(items.flatMap(item =>
        (item.members ? [item, ...item.members] : [item]).map(entry => [entry.value, item] as [string, NamedItem])));
    $: selectedRows = rowsOf(selected, rowByValue);
    $: sortableItems = sortable
        ? [...selectedRows.keys()].filter((row): row is NamedItem =>
            typeof row !== "string" && matchesRow(row, queryParts))
        : [];
    $: matchingItems = items.flatMap(item =>
        matches(item, queryParts) ? item : (item.members ?? []).filter(member => matches(member, queryParts)));
    $: selectedItems = matchingItems.filter(item => isTicked(item, selected, rowByValue));
    $: availableItems = matchingItems.filter(item => !isTicked(item, selected, rowByValue));

    const layer = escapeLayer(() => searchQuery = "");
    $: layer.setOpen(searchQuery !== "");

    function matches(item: NamedItem, queryParts: string[]) {
        const name = item.name.toLowerCase();
        return queryParts.every(part => name.includes(part));
    }

    function matchesRow(row: NamedItem, queryParts: string[]) {
        return matches(row, queryParts) || (row.members ?? []).some(member => matches(member, queryParts));
    }

    function isTicked(item: NamedItem, selected: string[], rowByValue: Map<string, NamedItem>) {
        const row = rowByValue.get(item.value);
        const entries = [item, ...(item.members ?? []), ...(row?.declared ? [row] : [])];
        return entries.some(entry => selected.includes(entry.value));
    }

    function rowsOf(values: string[], rowByValue: Map<string, NamedItem>) {
        const rows = new Map<NamedItem | string, string[]>();

        for (const value of values) {
            const row = rowByValue.get(value) ?? value;
            rows.set(row, [...(rows.get(row) ?? []), value]);
        }

        return rows;
    }

    function change(values: string[]) {
        dispatch("change", sortable ? [...rowsOf(values, rowByValue).values()].flat() : values);
    }

    function setTicked(values: string[], enabled: boolean) {
        change(enabled
            ? [...selected, ...values.filter(value => !selected.includes(value))]
            : selected.filter(value => !values.includes(value)));
    }

    function toggle(item: NamedItem, enabled: boolean) {
        const row = rowByValue.get(item.value);
        if (row && row !== item) {
            toggleMembers(row, [item.value], enabled);
        } else {
            setTicked([item.value], enabled);
        }
    }

    function toggleMembers(group: NamedItem, values: string[], enabled: boolean) {
        if (!group.declared) {
            setTicked(values, enabled);
            return;
        }

        const members = (group.members ?? []).map(member => member.value);
        const ticked = selected.includes(group.value) ? members : members.filter(value => selected.includes(value));
        const next = enabled ? [...new Set([...ticked, ...values])] : ticked.filter(value => !values.includes(value));
        const kept = selected.filter(value => value !== group.value && !members.includes(value));
        change([...kept, ...(next.length === members.length ? [group.value] : next)]);
    }

    function toggleExpanded(group: NamedItem) {
        expanded = expanded.includes(group.value)
            ? expanded.filter(value => value !== group.value)
            : [...expanded, group.value];
    }

    function handleSort(e: { oldIndex: number, newIndex: number }) {
        const sorted: (NamedItem | string)[] = [...sortableItems];
        sorted.splice(e.newIndex, 0, ...sorted.splice(e.oldIndex, 1));
        sortableRenderKey++;
        change([...new Set([...sorted, ...selectedRows.keys()])].flatMap(row => selectedRows.get(row) ?? []));
    }

    function handleGroupSort(group: NamedItem, values: string[]) {
        change([...selectedRows].flatMap(([row, rowValues]) => row === group ? values : rowValues));
    }
</script>

<div class="list-item-list">
    <input type="text" placeholder="Search" class="search-input" bind:value={searchQuery} spellcheck="false">
    {#if sortable}
        <div class="list-heading">Selected</div>
        {#key sortableRenderKey}
            <SortableList class="selected-results" forceFallback={true} fallbackOnBody={true} fallbackTolerance={3}
                          animation={150} onUpdate={handleSort}>
                {#each sortableItems as item (item.value)}
                    <DraggableItem>
                        {#if item.members}
                            <ListGroup group={item} {selected} {sortable} grayscale={false}
                                       expanded={expanded.includes(item.value)}
                                       on:expand={() => toggleExpanded(item)}
                                       on:toggle={e => toggleMembers(item, e.detail.values, e.detail.enabled)}
                                       on:sort={e => handleGroupSort(item, e.detail)}/>
                        {:else}
                            <ListItem value={item.value} name={item.name} icon={item.icon}
                                      enabled={true} on:toggle={() => setTicked([item.value], false)}/>
                        {/if}
                    </DraggableItem>
                {/each}
            </SortableList>
        {/key}
    {/if}
    {#if !sortable}
        <div class="list-heading">Selected</div>
        <div class="results selected-results">
            <VirtualList items={selectedItems} let:item>
                {#if item.members}
                    <ListGroup group={item} {selected} {sortable} grayscale={false}
                               expanded={expanded.includes(item.value)}
                               on:expand={() => toggleExpanded(item)}
                               on:toggle={e => toggleMembers(item, e.detail.values, e.detail.enabled)}
                               on:sort={e => handleGroupSort(item, e.detail)}/>
                {:else}
                    <ListItem value={item.value} name={item.name} icon={item.icon}
                              enabled={true} on:toggle={e => toggle(item, false)}/>
                {/if}
            </VirtualList>
        </div>
    {/if}
    <div class="list-heading">Available</div>
    <div class="results available-results">
        <VirtualList items={availableItems} let:item>
            {#if item.members}
                <ListGroup group={item} {selected} {sortable} expanded={expanded.includes(item.value)}
                           on:expand={() => toggleExpanded(item)}
                           on:toggle={e => toggleMembers(item, e.detail.values, e.detail.enabled)}
                           on:sort={e => handleGroupSort(item, e.detail)}/>
            {:else}
                <ListItem value={item.value} name={item.name} icon={item.icon} grayscale={item.group}
                          enabled={false} on:toggle={e => toggle(item, true)}/>
            {/if}
        </VirtualList>
    </div>
</div>

<style lang="scss">
  .list-heading {
    margin: 8px 0 4px;
    color: var(--clickgui-text-dimmed-color);
    font-size: 11px;
    font-weight: 600;
  }

  .selected-results,
  .available-results {
    &.results {
      height: 150px;
      min-height: 100px;
      max-height: 300px;
    }
  }

  .results {
    overflow-y: auto;
    overflow-x: hidden;
    position: relative;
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
