<script lang="ts">
    import Tab from "../../../common/modal/Tab.svelte";
    import Dropzone from "../../../common/Dropzone.svelte";
    import {
        addMicrosoftAccountCookieContent,
        addMicrosoftAccountCookieFile,
        openFileDialog,
    } from "../../../../../integration/rest";
    import {listen} from "../../../../../integration/ws";

    let loading = false;
    let selectedName = "";
    let error = "";

    listen("accountManagerAddition", e => {
        loading = false;
        error = e.error ?? "";
    });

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
        const {file} = await openFileDialog({
            mode: "OPEN_FILE",
            supportedExtensions: ["txt", "zip"],
        });
        if (file) {
            await submit(file.split(/[\\/]/).pop() ?? file, () => addMicrosoftAccountCookieFile(file));
        }
    }

    function handleDrop({detail: [file]}: CustomEvent<File[]>) {
        submit(file.name, () => addMicrosoftAccountCookieContent(file.name, file));
    }
</script>

<Tab>
    <Dropzone
        label="Drop cookie file (.txt or .zip)"
        loadingLabel="Signing in..."
        {selectedName}
        {loading}
        {error}
        on:click={selectCookieFile}
        on:drop={handleDrop}
    />
</Tab>
