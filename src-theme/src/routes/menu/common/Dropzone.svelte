<script lang="ts">
    import {createEventDispatcher} from "svelte";
    import CircleLoader from "./CircleLoader.svelte";

    export let label: string;
    export let selectedName = "";
    export let loading = false;
    export let loadingLabel = "Loading...";
    export let error = "";

    let dragging = false;

    const dispatch = createEventDispatcher<{
        click: void;
        drop: File[];
    }>();

    function handleDragLeave(e: DragEvent) {
        if (!(e.currentTarget as HTMLElement).contains(e.relatedTarget as Node | null)) {
            dragging = false;
        }
    }

    function handleDrop(e: DragEvent) {
        dragging = false;
        const files = Array.from(e.dataTransfer?.files ?? []);
        if (files.length > 0 && !loading) {
            dispatch("drop", files);
        }
    }

    function handleClick() {
        if (!loading) {
            dispatch("click");
        }
    }
</script>

<button
    type="button"
    class="dropzone"
    class:dragging
    class:error
    aria-disabled={loading}
    on:dragover|preventDefault={() => dragging = !loading}
    on:dragleave={handleDragLeave}
    on:drop|preventDefault={handleDrop}
    on:click={handleClick}
>
    {#if loading}
        <CircleLoader/>
    {/if}
    <img class="icon" src="img/menu/icon-plus-circle.svg" alt="" width="28" height="28">
    <span class="title">
        {selectedName || label}
    </span>
    <span class="subtitle">
        {loading ? loadingLabel : error || "or click to browse"}
    </span>
</button>

<style lang="scss">
  .dropzone {
    position: relative;
    display: flex;
    flex-direction: column;
    align-items: center;
    justify-content: center;
    gap: 8px;
    width: 100%;
    padding: 28px 60px;
    border-radius: 5px;
    background-color: var(--menu-input-background-color);
    border: 2px dashed var(--menu-base-50-color);
    font-family: "Inter", sans-serif;
    transition: ease border-color .2s, ease background-color .2s, ease opacity .2s;
    text-align: center;

    &.error {
      border-color: var(--menu-error-color);

      .subtitle {
        color: var(--menu-error-color);
      }
    }

    &:not([aria-disabled="true"]) {
      cursor: pointer;

      &:hover, &:focus-visible, &.dragging {
        border-color: var(--accent-color);
        background-color: var(--accent-subtle-background-color);
      }
    }

    &[aria-disabled="true"] {
      opacity: .6;
    }

    .icon {
      width: 28px;
      height: 28px;
      opacity: 0.85;
    }

    .title {
      max-width: 100%;
      overflow: hidden;
      text-overflow: ellipsis;
      white-space: nowrap;
      font-size: 16px;
      font-weight: 500;
      color: var(--menu-text-color);
    }

    .subtitle {
      font-size: 13px;
      color: var(--menu-text-dimmed-color);
    }
  }
</style>
