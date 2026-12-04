<script lang="ts">
    import {portal} from "../../../../integration/util";
    import {scaleFactor} from "../../clickgui_store";
    import {backOut} from "svelte/easing";
    import {scale} from "svelte/transition";

    export let text: string;
    export let below = false;

    let hovered = false;
    let icon: HTMLElement;
    let position = {top: 0, left: 0};

    function show() {
        const bounds = icon.getBoundingClientRect();
        position = {
            top: (below ? bounds.bottom + 15 : bounds.top - 15) + window.scrollY,
            left: bounds.left + bounds.width / 2 + window.scrollX
        };
        hovered = true;
    }
</script>

<span role="button"
      class="tooltip"
      tabindex="0"
      on:mouseenter={show}
      on:mouseleave={() => hovered = false}
>
    <img bind:this={icon} src="img/clickgui/icon-question-mark.svg" alt="">
    {#if hovered}
        <span class="text"
              class:below
              use:portal
              transition:scale={{duration: 200, easing: backOut, start: 0.9}}
              style="top: {position.top}px; left: {position.left}px; --factor: {$scaleFactor * 50}%"
        >
            {text}
        </span>
    {/if}
</span>

<style lang="scss">
  @use "preset" as *;

  img {
    width: 10px;
    height: auto;
  }

  .tooltip {
    position: relative;
    margin-left: 5px;
    align-content: center;
    align-items: center;
  }

  .text {
    position: absolute;
    z-index: $editor-z-index;
    transform: translate(-50%, -100%) scale(var(--factor));
    transform-origin: bottom;
    color: var(--clickgui-text-color);
    width: 150px;
    border-radius: 3px;
    padding: 2px;
    background-color: var(--clickgui-base-85-color);
    outline: 1px solid color-mix(in srgb, var(--clickgui-text-color) 15%, black);
    font-size: 12px;

    &.below {
      transform: translateX(-50%) scale(var(--factor));
      transform-origin: top;
    }
  }
</style>
