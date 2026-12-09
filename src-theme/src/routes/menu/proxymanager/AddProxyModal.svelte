<script lang="ts">
    import Modal from "../common/modal/Modal.svelte";
    import IconTextInput from "../common/setting/IconTextInput.svelte";
    import SwitchSetting from "../common/setting/SwitchSetting.svelte";
    import ButtonSetting from "../common/setting/ButtonSetting.svelte";
    import {addProxy as addProxyRest, openLink} from "../../../integration/rest";
    import {listen} from "../../../integration/ws";
    import type {ProxyCheckResultEvent} from "../../../integration/events";
    import SingleSelect from "../common/setting/select/SingleSelect.svelte";

    export let visible: boolean;

    $: disabled = validateInput(requiresAuthentication, hostPort, proxyType, username, password);
    $: {
        if (!requiresAuthentication) {
            username = "";
            password = "";
        }
    }

    let requiresAuthentication = false;
    let proxyType = "SOCKS5";
    let hostPort = "";
    let username = "";
    let password = "";
    let proxyLogin = false;
    let proxyResourcePacks = true;
    let proxyDns = true;
    let submitted: [string, number] | null = null;
    let loading = false;

    function validateInput(requiresAuthentication: boolean, host: string, proxyType: string, username: string, password: string): boolean {
        let valid = /.+:[0-9]+/.test(host);

        if (requiresAuthentication) {
            valid &&= (username.length > 0 || proxyType === "HYSTERIA2") && password.length > 0;
        }

        return !valid;
    }

    async function addProxy() {
        if (disabled) {
            return;
        }
        const [host, port] = splitHostPort(hostPort);

        submitted = [host, port];
        loading = true;
        await addProxyRest(host, port, username, password, proxyType, proxyLogin, proxyResourcePacks, proxyDns);
    }

    function splitHostPort(hostPort: string): [string, number] {
        const colon = hostPort.lastIndexOf(":");
        return [hostPort.slice(0, colon).replace(/^\[(.*)]$/, "$1"), parseInt(hostPort.slice(colon + 1))];
    }

    listen("proxyCheckResult", (e: ProxyCheckResultEvent) => {
        if (!submitted || (e.proxy && (e.proxy.host !== submitted[0] || e.proxy.port !== submitted[1]))) {
            return;
        }
        submitted = null;
        loading = false;
        if (!e.error) {
            visible = false;
            cleanup();
        }
    });

    function cleanup() {
        requiresAuthentication = false;
        proxyType = "SOCKS5";
        hostPort = "";
        username = "";
        password = "";
        proxyLogin = false;
        proxyResourcePacks = true;
        proxyDns = true;
    }
</script>

<Modal title="Add Proxy" bind:visible={visible} on:close={cleanup}>
    <IconTextInput title="Host:Port" icon="server" pattern=".+:[0-9]+" bind:value={hostPort}/>
    <SingleSelect title="Proxy Type" options={["SOCKS5", "HTTP", "HTTPS", "MASQUE", "HYSTERIA2"]} bind:value={proxyType}/>
    <SwitchSetting title="Requires Authentication" bind:value={requiresAuthentication}/>
    {#if requiresAuthentication}
        <IconTextInput title="Username" icon="user" bind:value={username}/>
        <IconTextInput title="Password" icon="lock" type="password" bind:value={password}/>
    {/if}
    <SwitchSetting title="Proxy Microsoft Login" bind:value={proxyLogin}/>
    <SwitchSetting title="Proxy Resource Packs" bind:value={proxyResourcePacks}/>
    <SwitchSetting title="Proxy DNS" bind:value={proxyDns}/>
    <ButtonSetting title="Add Proxy" {disabled} on:click={addProxy} listenForEnter={true} {loading}/>
    <ButtonSetting title="Get Proxy" on:click={() => openLink("PROXY_WEBSITE")} secondary={true}/>
</Modal>
