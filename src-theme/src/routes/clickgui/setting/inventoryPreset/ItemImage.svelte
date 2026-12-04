<script lang="ts">
    import type {PresetItem} from "../../../../integration/types";
    import {itemTextureUrl} from "../../../../integration/rest";
    import {itemGroups} from "./itemGroups";

    export let item: PresetItem;
</script>

{#if item.type === "SINGLE"}
    <img src={itemTextureUrl(item.item)} alt={item.item}/>
{:else if item.type === "GROUP"}
    <img class="group" src={itemTextureUrl(itemGroups[item.group].item)} alt={item.group}/>
{:else}
    <img src="img/menu/icon-lock.svg" alt="Ignore"/>
{/if}

<style lang="scss">
  img {
    width: 100%;
    height: 100%;
  }

  .group {
    filter: grayscale(1);
  }
</style>
