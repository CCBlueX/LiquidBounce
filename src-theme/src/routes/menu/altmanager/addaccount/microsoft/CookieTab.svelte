<script lang="ts">
    import ButtonSetting from "../../../common/setting/ButtonSetting.svelte";
    import Tab from "../../../common/modal/Tab.svelte";
    import {
        addMicrosoftAccountCookieContent,
        addMicrosoftAccountCookieFile,
        openFileDialog,
    } from "../../../../../integration/rest";
    import {listen} from "../../../../../integration/ws";

    let loading = false;
    let dragging = false;
    let selectedName = "";

    listen("accountManagerAddition", () => {
        loading = false;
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

    async function handleFiles(files: FileList | null) {
        if (!files || files.length === 0 || loading) {
            return;
        }
        const file = files[0];
        selectedName = file.name;
        loading = true;
        try {
            const buffer = await file.arrayBuffer();
            await addMicrosoftAccountCookieContent(file.name, toBase64(buffer));
        } catch {
            loading = false;
        }
    }

    async function selectCookieFile() {
        if (loading) {
            return;
        }
        const result = await openFileDialog({
            mode: "OPEN_FILE",
            supportedExtensions: ["txt", "zip"],
        });
        if (!result.file) {
            return;
        }
        selectedName = result.file.split(/[\\/]/).pop() ?? result.file;
        loading = true;
        try {
            await addMicrosoftAccountCookieFile(result.file);
        } catch {
            loading = false;
        }
    }

    function handleDragLeave(e: DragEvent) {
        if (!e.currentTarget || !(e.currentTarget as HTMLElement).contains(e.relatedTarget as Node | null)) {
            dragging = false;
        }
    }

    function handleDrop(e: DragEvent) {
        dragging = false;
        handleFiles(e.dataTransfer?.files ?? null);
    }
</script>

<Tab>
    <!-- svelte-ignore a11y_click_events_have_key_events -->
    <!-- svelte-ignore a11y_no_static_element_interactions -->
    <div
        class="dropzone"
        class:dragging
        on:dragover|preventDefault={() => dragging = true}
        on:dragleave={handleDragLeave}
        on:drop|preventDefault={handleDrop}
        on:click={selectCookieFile}
    >
        <img class="icon" src="img/menu/icon-plus-circle.svg" alt="upload">
        <div class="title">
            {selectedName || "Drop cookie file (.txt or .zip)"}
        </div>
        <div class="subtitle">
            or click to browse
        </div>
    </div>

    <ButtonSetting title="Select Cookie File" on:click={selectCookieFile} {loading}/>
</Tab>

<style lang="scss">
  .dropzone {
    display: flex;
    flex-direction: column;
    align-items: center;
    justify-content: center;
    gap: 8px;
    padding: 28px 20px;
    border-radius: 5px;
    background-color: var(--menu-input-background-color);
    border: 2px dashed var(--menu-base-50-color);
    cursor: pointer;
    transition: ease border-color .2s, ease background-color .2s;
    text-align: center;

    &:hover, &.dragging {
      border-color: var(--accent-color);
      background-color: var(--accent-subtle-background-color);
    }

    .icon {
      width: 28px;
      height: 28px;
      opacity: 0.85;
    }

    .title {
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
