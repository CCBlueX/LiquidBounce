<script lang="ts">
    export let name: string;
    export let icon: string | undefined = undefined;
    export let selected = false;
    export let dimmed = false;
    export let grayscale = false;
</script>

<button class="swatch" class:selected class:dimmed class:grayscale title={name} on:click on:mouseenter on:mouseleave>
    {#if icon}
        <img src={icon} alt={name} draggable="false">
    {/if}
</button>

<style lang="scss">
  .swatch {
    width: 20px;
    height: 20px;
    padding: 2px;
    border: none;
    border-radius: 3px;
    outline: 1px solid var(--clickgui-grid-color);
    outline-offset: -1px;
    background-color: transparent;
    cursor: pointer;

    &.selected {
      outline-color: var(--accent-color);
    }

    &.dimmed img {
      opacity: 0.35;
    }

    &.grayscale img {
      filter: grayscale(1);
    }

    img {
      display: block;
      width: 100%;
      height: 100%;
    }
  }
</style>
