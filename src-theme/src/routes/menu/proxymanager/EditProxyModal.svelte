<script lang="ts">
    import Modal from "../common/modal/Modal.svelte";
    import IconTextInput from "../common/setting/IconTextInput.svelte";
    import SwitchSetting from "../common/setting/SwitchSetting.svelte";
    import ButtonSetting from "../common/setting/ButtonSetting.svelte";
    import {editProxy as editProxyRest} from "../../../integration/rest";
    import {listen} from "../../../integration/ws";
    import type {ProxyCheckResultEvent} from "../../../integration/events";
    import SingleSelect from "../common/setting/select/SingleSelect.svelte";

    export let visible: boolean;
    export let id: number;
    export let proxyType: string;
    export let host: string;
    export let port: number;
    export let username: string;
    export let hasPassword: boolean;
    export let requiresAuthentication: boolean;
    export let proxyLogin: boolean;
    export let proxyResourcePacks: boolean;
    export let proxyDns: boolean;

    let hostPort = host.includes(":") ? `[${host}]:${port}` : `${host}:${port}`;
    let password = "";
    let submitted: [string, number] | null = null;
    let loading = false;

    $: disabled = validateInput(requiresAuthentication, hostPort, proxyType, username, password);
    $: {
        if (!requiresAuthentication) {
            username = "";
            password = "";
        }
    }

    function validateInput(requiresAuthentication: boolean, hostPort: string, proxyType: string, username: string, password: string): boolean {
        let valid = /.+:[0-9]+/.test(hostPort);

        if (requiresAuthentication) {
            valid &&= (username.length > 0 || proxyType === "HYSTERIA2") && (password.length > 0 || hasPassword);
        }

        return !valid;
    }

    async function editProxy() {
        if (disabled) {
            return;
        }

        const [host, port] = splitHostPort(hostPort);

        submitted = [host, port];
        loading = true;
        await editProxyRest(id, host, port, username, password, proxyType, proxyLogin, proxyResourcePacks, proxyDns);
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
        }
    });
</script>

<Modal title="Edit Proxy" bind:visible={visible}>
    <IconTextInput title="Host:Port" icon="server" pattern=".+:[0-9]+" bind:value={hostPort}/>
    <SingleSelect title="Proxy Type" options={["SOCKS5", "HTTP", "HTTPS", "MASQUE", "HYSTERIA2"]} bind:value={proxyType}/>
    <SwitchSetting title="Requires Authentication" bind:value={requiresAuthentication}/>
    {#if requiresAuthentication}
        <IconTextInput title="Username" icon="user" bind:value={username}/>
        <IconTextInput title={hasPassword ? "Password (empty keeps it)" : "Password"} icon="lock" type="password" bind:value={password}/>
    {/if}
    <SwitchSetting title="Proxy Microsoft Login" bind:value={proxyLogin}/>
    <SwitchSetting title="Proxy Resource Packs" bind:value={proxyResourcePacks}/>
    <SwitchSetting title="Proxy DNS" bind:value={proxyDns}/>
    <ButtonSetting title="Edit Proxy" {disabled} on:click={editProxy} listenForEnter={true} {loading}/>
</Modal>
