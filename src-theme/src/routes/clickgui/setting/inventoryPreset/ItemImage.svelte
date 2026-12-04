<script lang="ts">
    import type {PresetItem} from "../../../../integration/types";
    import {REST_BASE} from "../../../../integration/host";
    import {itemGroups} from "./itemGroups";

    export let item: PresetItem;
</script>

{#if item.type === "SINGLE"}
    <img src="{REST_BASE}/api/v1/client/resource/itemTexture?id={item.item}" alt={item.item}/>
{:else if item.type === "GROUP"}
    <img src="img/clickgui/{itemGroups[item.group].icon}" alt={item.group}/>
{:else}
    <img src="img/clickgui/icon-ignore.svg" alt="Ignore"/>
{/if}

<style lang="scss">
  img {
    width: 100%;
    height: 100%;
  }
</style>
