<script lang="ts">
  import { Icon } from "@figlock/ui";
  import { tick } from "svelte";

  import { COMMON_KINDS, DEVELOPER_KINDS, kindInfo, type Kind } from "./items";

  type Props = {
    /** The vault already holds a developer item, so "More" opens expanded. */
    expanded?: boolean;
    onpick: (kind: Kind) => void;
    onclose: () => void;
  };
  let { expanded = false, onpick, onclose }: Props = $props();

  // svelte-ignore state_referenced_locally
  let more = $state(expanded);
  let menu = $state<HTMLElement>();

  const row =
    "grid min-h-12 w-full grid-cols-[2rem_minmax(0,1fr)] items-center gap-3 rounded-(--radius-sm) px-2 py-1.5 text-left hover:bg-surface-sunken focus-visible:outline-offset-[-2px]";

  $effect(() => {
    menu?.querySelector<HTMLElement>("button")?.focus();
  });

  async function toggle() {
    more = !more;
    if (more) {
      await tick();
      menu?.querySelector<HTMLElement>("[data-dev] button")?.focus();
    }
  }

  function keys(e: KeyboardEvent) {
    if (e.key === "Escape") {
      e.preventDefault();
      e.stopPropagation();
      onclose();
      return;
    }
    const step = e.key === "ArrowDown" ? 1 : e.key === "ArrowUp" ? -1 : 0;
    if (!step || !menu) return;
    const all = [...menu.querySelectorAll<HTMLElement>("button")];
    const at = all.indexOf(document.activeElement as HTMLElement);
    e.preventDefault();
    all[(at + step + all.length) % all.length]?.focus();
  }
</script>

<svelte:window
  onpointerdown={(e) => {
    const host = menu?.parentElement;
    if (host && e.target instanceof Node && !host.contains(e.target)) onclose();
  }}
/>

{#snippet kindRow(kind: Kind)}
  {@const k = kindInfo(kind)}
  <li>
    <button type="button" onclick={() => onpick(kind)} aria-label="{k.label}. {k.desc}" class={row}>
      <span
        class="grid size-8 place-items-center rounded-(--radius-sm) bg-surface-sunken text-text-secondary"
      >
        <Icon name={k.icon} size={18} />
      </span>
      <span class="grid min-w-0">
        <span class="font-semibold">{k.label}</span>
        <span class="text-(length:--text-sm) leading-5 text-text-secondary">{k.desc}</span>
      </span>
    </button>
  </li>
{/snippet}

<div
  bind:this={menu}
  role="dialog"
  aria-label="New secret"
  tabindex="-1"
  onkeydown={keys}
  class="absolute top-full right-0 z-50 mt-2 w-85 max-w-[calc(100vw-2rem)] rounded-(--radius-md) border border-border bg-surface-raised p-3 shadow-lg"
>
  <div class="mb-3 flex h-8 items-center justify-center">
    <h2 class="text-(length:--text-md) font-semibold">New secret</h2>
  </div>
  <div class="rounded-(--radius-md) bg-surface p-1">
    <ul class="flex flex-col">
      {#each COMMON_KINDS as kind (kind)}{@render kindRow(kind)}{/each}
    </ul>
    <button
      type="button"
      onclick={toggle}
      aria-expanded={more}
      aria-controls="add-developer-types"
      class="flex h-9 w-full items-center gap-2 rounded-(--radius-sm) px-2 text-left text-(length:--text-sm) font-medium text-text-secondary hover:bg-surface-sunken focus-visible:outline-offset-[-2px]"
    >
      <span class="grid size-8 place-items-center"
        ><Icon name={more ? "chevron-down" : "chevron-right"} size={16} /></span
      >
      <span class="flex-1">More</span>
      <span class="sr-only">{more ? "expanded" : "collapsed"}. Developer item types</span>
    </button>
  </div>
  <div id="add-developer-types" data-dev hidden={!more}>
    {#if more}
      <h3 class="px-2 pt-3 pb-1 text-(length:--text-xs) leading-4 font-medium text-text-tertiary">
        Developer
      </h3>
      <ul class="flex flex-col rounded-(--radius-md) bg-surface p-1">
        {#each DEVELOPER_KINDS as kind (kind)}{@render kindRow(kind)}{/each}
      </ul>
    {/if}
  </div>
  <button
    type="button"
    onclick={onclose}
    aria-label="Close"
    class="absolute top-3 right-3 grid size-8 place-items-center rounded-full bg-surface-sunken text-text-secondary hover:bg-border"
  >
    <Icon name="x" size={14} />
  </button>
  <p class="px-2 pt-3 pb-1 text-(length:--text-xs) leading-4 text-text-tertiary">
    Press Shift+Cmd+N to open this menu anytime.
  </p>
</div>
