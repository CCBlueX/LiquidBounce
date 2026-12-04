<script lang="ts">
    import "nouislider/dist/nouislider.css";
    import "../nouislider.scss";
    import type {NamedItem, PresetItem, PresetLimit, RegistryItem} from "../../../../integration/types";
    import noUiSlider, {type API} from "nouislider";
    import {createEventDispatcher, onMount} from "svelte";
    import ExpandArrow from "../common/ExpandArrow.svelte";
    import ValueInput from "../common/ValueInput.svelte";
    import ItemList from "./ItemList.svelte";

    export let limit: PresetLimit;
    export let choices: NamedItem[];
    export let groups: Record<string, RegistryItem>;

    const dispatch = createEventDispatcher();

    let slider: HTMLElement;
    let apiSlider: API;
    let expanded = false;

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
        .map(item => item.type === "SINGLE" ? item.item : item.type === "GROUP" ? item.group : item.type)
        .map(value => choices.find(choice => choice.value === value)?.name ?? value)
        .join(", ");

    function setItems(items: PresetItem[]) {
        limit.items = items;
        dispatch(items.length > 0 ? "change" : "remove");
    }
</script>

<div class="limit">
    <!-- svelte-ignore a11y-no-static-element-interactions -->
    <div class="head" on:contextmenu|preventDefault={() => expanded = !expanded}>
        <div class="name">{name}</div>
        <ValueInput valueType="int" value={limit.count} on:change={e => apiSlider.set(e.detail.value)}/>
        <ExpandArrow bind:expanded/>
    </div>

    <div bind:this={slider} class="slider"></div>

    {#if expanded}
        <div class="nested-settings">
            <ItemList items={limit.items} {choices} {groups} on:change={e => setItems(e.detail)}/>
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
