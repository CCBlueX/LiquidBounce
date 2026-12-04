<script lang="ts">
    import type {NamedItem} from "../../../../integration/types";
    import {createEventDispatcher} from "svelte";
    import ListItem from "../list/ListItem.svelte";
    import SearchableList from "../list/SearchableList.svelte";

    export let values: string[];
    export let choices: NamedItem[];
    export let sortable = false;

    const dispatch = createEventDispatcher<{ change: string[] }>();

    function handleToggle(e: CustomEvent<{ value: string, enabled: boolean }>) {
        dispatch("change", e.detail.enabled
            ? [...values, e.detail.value]
            : values.filter(value => value !== e.detail.value));
    }
</script>

<SearchableList items={choices} selected={values} {sortable} on:sort={e => dispatch("change", e.detail)} let:item>
    <ListItem value={item.value} name={item.name} icon={item.icon} grayscale={item.group}
              enabled={values.includes(item.value)} on:toggle={handleToggle}/>
</SearchableList>
