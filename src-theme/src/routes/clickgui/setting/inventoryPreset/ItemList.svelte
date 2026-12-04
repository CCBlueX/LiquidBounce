<script lang="ts">
    import type {NamedItem, PresetItem, RegistryItem} from "../../../../integration/types";
    import {createEventDispatcher} from "svelte";
    import {SortableList} from "@jhubbardsf/svelte-sortablejs";
    import {escapeLayer} from "../../../../integration/escape";
    import DraggableItem from "../common/DraggableItem.svelte";
    import RemovableItem from "../common/RemovableItem.svelte";
    import SettingButton from "../common/SettingButton.svelte";
    import ListItem from "../list/ListItem.svelte";
    import SearchableList from "../list/SearchableList.svelte";

    export let items: PresetItem[];
    export let choices: NamedItem[];
    export let groups: Record<string, RegistryItem>;
    export let label = "Add item";

    const dispatch = createEventDispatcher<{ change: PresetItem[] }>();

    let showChooser = false;
    let sortableRenderKey = 0;

    const layer = escapeLayer(() => showChooser = false);
    $: layer.setOpen(showChooser);

    $: values = items.map(item =>
        item.type === "SINGLE" ? item.item : item.type === "GROUP" ? item.group : item.type);
    $: selected = values.map(value =>
        choices.find(choice => choice.value === value) ?? {value, name: value, icon: undefined});

    function handleAdd(value: string) {
        showChooser = false;
        dispatch("change", [
            ...items,
            value in groups ? {type: "GROUP", group: value} : {type: "SINGLE", item: value},
        ]);
    }

    function handleSort(e: { oldIndex?: number, newIndex?: number }) {
        if (e.oldIndex === undefined || e.newIndex === undefined) {
            return;
        }

        const sorted = [...items];
        sorted.splice(e.newIndex, 0, ...sorted.splice(e.oldIndex, 1));
        sortableRenderKey++;
        dispatch("change", sorted);
    }
</script>

{#if selected.length > 0}
    <div class="selected-items">
        {#key sortableRenderKey}
            <SortableList class="" forceFallback={true} fallbackOnBody={true} animation={150} onEnd={handleSort}>
                {#each selected as item, index}
                    <DraggableItem>
                        <RemovableItem on:remove={() => dispatch("change", items.filter((_, i) => i !== index))}>
                            <ListItem value={item.value} name={item.name} icon={item.icon}
                                      grayscale={item.value in groups} enabled={false}
                                      showEnabledState={false} pointerCursor={false}/>
                        </RemovableItem>
                    </DraggableItem>
                {/each}
            </SortableList>
        {/key}
    </div>
{/if}

<SettingButton value={showChooser ? "Cancel" : label} on:click={() => showChooser = !showChooser}/>

{#if showChooser}
    <div class="chooser">
        <SearchableList items={choices.filter(choice => !values.includes(choice.value))} let:item>
            <ListItem value={item.value} name={item.name} icon={item.icon} grayscale={item.value in groups}
                      enabled={false} showEnabledState={false} on:toggle={() => handleAdd(item.value)}/>
        </SearchableList>
    </div>
{/if}

<style lang="scss">
  .selected-items {
    max-height: 200px;
    margin-bottom: 10px;
    overflow-y: auto;
  }

  .chooser {
    margin-top: 10px;
  }
</style>
