<script lang="ts">
    import {listen} from "../../../integration/ws";
    import type {TpAuraStatusEvent} from "../../../integration/events";

    let status: TpAuraStatusEvent | null = null;

    listen("tpAuraStatus", (event) => {
        status = event.phase ? event : null;
    });
</script>

{#if status}
    <div class="tpaura-hud" class:idle={status.phase === "idle"}>
        <div class="row">
            <span class="title">TpAura</span>
            <span class="phase">{status.phase}</span>
            {#if status.target}
                <span class="muted">{status.target} {status.distance.toFixed(1)}m</span>
            {/if}
        </div>
        {#if status.lead > 0 || status.total > 0}
            <div class="row">
                {#if status.lead > 0}
                    <span class="muted">lead {status.lead.toFixed(1)}t</span>
                {/if}
                {#if status.total > 0}
                    <span>{Math.round(status.hits * 100 / status.total)}% ({status.total})</span>
                    <span class="dots">
                        {#each status.history as hit}
                            <span class="dot" class:hit></span>
                        {/each}
                    </span>
                {/if}
            </div>
        {/if}
    </div>
{/if}

<style lang="scss">
  .tpaura-hud {
    display: flex;
    flex-direction: column;
    gap: 3px;
    padding: 6px 9px;
    border-radius: 5px;
    background-color: color-mix(in srgb, var(--surface-color) 68%, transparent);
    color: var(--text-color);
    font-size: 12px;
    font-weight: 500;
    white-space: nowrap;
  }

  .row {
    display: flex;
    align-items: center;
    gap: 8px;
  }

  .title {
    font-weight: 600;
  }

  .phase {
    color: var(--accent-color);
  }

  .idle .phase,
  .muted {
    color: var(--text-dimmed-color);
  }

  .dots {
    display: flex;
    gap: 3px;
  }

  .dot {
    width: 5px;
    height: 5px;
    background-color: var(--error-color);

    &.hit {
      background-color: var(--success-color);
    }
  }
</style>
