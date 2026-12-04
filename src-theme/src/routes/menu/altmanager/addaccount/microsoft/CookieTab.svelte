<script lang="ts">
    import Tab from "../../../common/modal/Tab.svelte";
    import CircleLoader from "../../../common/CircleLoader.svelte";
    import {
        addMicrosoftAccountCookieContent,
        addMicrosoftAccountCookieFile,
        openFileDialog,
    } from "../../../../../integration/rest";
    import {listen} from "../../../../../integration/ws";

    let loading = false;
    let dragging = false;
    let selectedName = "";
    let error = "";

    listen("accountManagerAddition", e => {
        loading = false;
        error = e.error ?? "";
    });

    function toBase64(buffer: ArrayBuffer): string {
        const bytes = new Uint8Array(buffer);
        let binary = "";
        const chunkSize = 0x8000;
        for (let i = 0; i < bytes.length; i += chunkSize) {
            binary += String.fromCharCode(...bytes.subarray(i, i + chunkSize));
        }
        return btoa(binary);
    }

    async function submit(name: string, request: () => Promise<void>) {
        selectedName = name;
        error = "";
        loading = true;
        try {
            await request();
        } catch {
            loading = false;
            error = "Could not load the file";
        }
    }

    async function selectCookieFile() {
        if (loading) {
            return;
        }
        const {file} = await openFileDialog({
            mode: "OPEN_FILE",
            supportedExtensions: ["txt", "zip"],
        });
        if (file) {
            await submit(file.split(/[\\/]/).pop() ?? file, () => addMicrosoftAccountCookieFile(file));
        }
    }

    function handleDragLeave(e: DragEvent) {
        if (!(e.currentTarget as HTMLElement).contains(e.relatedTarget as Node | null)) {
            dragging = false;
        }
    }

    function handleDrop(e: DragEvent) {
        dragging = false;
        const file = e.dataTransfer?.files[0];
        if (file && !loading) {
            submit(file.name, async () =>
                addMicrosoftAccountCookieContent(file.name, toBase64(await file.arrayBuffer())));
        }
    }
</script>

<Tab>
    <button
        type="button"
        class="dropzone"
        class:dragging
        class:error
        aria-disabled={loading}
        on:dragover|preventDefault={() => dragging = !loading}
        on:dragleave={handleDragLeave}
        on:drop|preventDefault={handleDrop}
        on:click={selectCookieFile}
    >
        {#if loading}
            <CircleLoader/>
        {/if}
        <img class="icon" src="img/menu/icon-plus-circle.svg" alt="" width="28" height="28">
        <span class="title">
            {selectedName || "Drop cookie file (.txt or .zip)"}
        </span>
        <span class="subtitle">
            {loading ? "Signing in..." : error || "or click to browse"}
        </span>
    </button>
</Tab>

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
