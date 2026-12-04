<script lang="ts">
    import type {PresetLimit} from "../../../../integration/types";
    import noUiSlider, {type API} from "nouislider";
    import {createEventDispatcher, onMount} from "svelte";
    import ValueInput from "../common/ValueInput.svelte";
    import ItemList from "./ItemList.svelte";

    export let limit: PresetLimit;

    const stackSize = 64;
    const unlimited = stackSize * 9 * 4;

    const dispatch = createEventDispatcher();

    let slider: HTMLElement;
    let apiSlider: API;

    onMount(() => {
        apiSlider = noUiSlider.create(slider, {
            start: limit.count,
            connect: "lower",
            range: {
                "min": [0, 1],
                "15%": [5, 1],
                "30%": [16, 16],
                "50%": [2 * stackSize, stackSize],
                "75%": [5 * stackSize, stackSize],
                "max": [unlimited],
            },
            step: 1,
        });

        apiSlider.on("update", values => {
            limit.count = parseInt(values[0].toString());
        });

        apiSlider.on("set", () => {
            dispatch("change");
        });
    });

    $: stacks = (limit.count / stackSize) | 0;
    $: rest = limit.count % stackSize;

    function setCount(stacks: number, rest: number) {
        apiSlider.set(stacks * stackSize + rest);
    }
</script>

<div class="limit">
    <ItemList bind:items={limit.items} on:change/>

    <div class="count">
        <div class="count-head">
            <span>Limit</span>
            <div class="count-value">
                {#if limit.count < unlimited}
                    <span class:muted={limit.count < stackSize}>{stackSize} x </span>
                    <ValueInput valueType="int" bind:value={stacks}
                                on:change={(e) => setCount(e.detail.value, rest)}/>
                    <span class:muted={limit.count < stackSize}> + </span>
                    <ValueInput valueType="int" bind:value={rest}
                                on:change={(e) => setCount(stacks, e.detail.value)}/>
                {:else}
                    <span>&infin;</span>
                {/if}
            </div>
        </div>
        <div bind:this={slider} class="slider"></div>
    </div>
</div>

<style lang="scss">
  .limit {
    gap: 10px;
    display: flex;
    width: 100%;
  }

  .count {
    flex-grow: 1;
    max-height: 35px;
    display: flex;
    flex-direction: column;
    justify-content: center;
  }

  .count-head {
    display: flex;
    font-size: 12px;
  }

  .count-value {
    margin-left: auto;
    color: var(--clickgui-text-color);

    & > span {
      line-height: 18px;
    }
  }

  .muted {
    color: color-mix(in srgb, var(--clickgui-text-dimmed-color) 60%, transparent);
  }

  .slider {
    margin-top: 3px;
    padding-right: 10px;
  }
</style>
