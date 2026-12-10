<script lang="ts">
    import "nouislider/dist/nouislider.css";
    import "../nouislider.scss";
    import type {NamedItem, LayoutLimit} from "../../../../integration/types";
    import noUiSlider, {type API} from "nouislider";
    import {createEventDispatcher, onMount} from "svelte";
    import ExpandArrow from "../common/ExpandArrow.svelte";
    import RemovableItem from "../common/RemovableItem.svelte";
    import ValueInput from "../common/ValueInput.svelte";
    import SearchableList from "../list/SearchableList.svelte";

    export let limit: LayoutLimit;
    export let choices: NamedItem[];

    const dispatch = createEventDispatcher();

    let slider: HTMLElement;
    let apiSlider: API;
    let expanded = limit.items.length === 0;

    onMount(() => {
        apiSlider = noUiSlider.create(slider, {
            start: limit.count,
            connect: "lower",
            range: {
                "min": [0, 1],
                "30%": [16, 1],
                "50%": [128, 1],
                "75%": [320, 1],
                "max": [36 * 64],
            },
        });

        apiSlider.on("update", values => {
            limit.count = parseInt(values[0].toString());
        });

        apiSlider.on("set", () => {
            dispatch("change");
        });
    });

    $: name = limit.items
        .map(value => choices.find(choice => choice.value === value)?.name ?? value)
        .join(", ");

    function setItems(items: string[]) {
        limit.items = items;
        dispatch("change");
    }
</script>

<div class="limit">
    <RemovableItem on:remove={() => dispatch("remove")}>
        <!-- svelte-ignore a11y-no-static-element-interactions -->
        <div class="head" on:contextmenu|preventDefault={() => expanded = !expanded}>
            <div class="name">{name || "Limit"}</div>
            <ValueInput valueType="int" value={limit.count} on:change={e => apiSlider.set(e.detail.value)}/>
            <ExpandArrow bind:expanded/>
        </div>
    </RemovableItem>

    <div bind:this={slider} class="slider"></div>

    {#if expanded}
        <div class="nested-settings">
            <SearchableList items={choices} selected={limit.items} on:change={e => setItems(e.detail)}/>
        </div>
    {/if}
</div>

<style lang="scss">
  .limit {
    padding: 7px 0 2px 0;
  }

  .head {
    display: flex;
  }

  .name {
    flex: 1;
    min-width: 0;
    color: var(--clickgui-text-color);
    font-size: 12px;
    font-weight: 500;
    text-overflow: ellipsis;
    white-space: nowrap;
    overflow: hidden;
  }

  .slider {
    padding-right: 10px;
  }

  .nested-settings {
    border-left: solid 2px var(--clickgui-setting-group-border-color);
    padding-left: 7px;
    margin-bottom: 10px;
  }
</style>
