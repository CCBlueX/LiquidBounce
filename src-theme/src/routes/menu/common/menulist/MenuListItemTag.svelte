<script lang="ts">
    export let text: string;
    export let variant: "default" | "error" = "default";
</script>

<div class="tag" class:error={variant === "error"}>
    {text}
</div>

<style lang="scss">

  .tag {
    background-color: var(--menu-list-tag-background-color);
    color: var(--menu-text-color);
    font-size: 12px;
    padding: 3px 10px;
    border-radius: 20px;
    margin-left: 10px;
    transition: ease color .2s, ease background-color .2s;
    transform: translateY(-3px);

    &.error {
      border: 1px solid var(--menu-error-color);
    }
  }
</style>
