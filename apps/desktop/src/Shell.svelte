<script lang="ts">
  import { Logo } from "@figlock/ui";
  import type { Snippet } from "svelte";

  type Props = {
    title: string;
    subtitle?: string;
    /** Where this screen is in a flow, such as "Step 1 of 4". */
    step?: string;
    /** A wider card, for the choice tiles. */
    wide?: boolean;
    children: Snippet;
  };
  let { title, subtitle, step, wide = false, children }: Props = $props();
</script>

<!--
  The card scrolls inside this box, not the page. macOS draws a page that scrolls under its translucent title bar
  (the lock icon showed through it), but clips what scrolls inside an element.
-->
<main class="h-screen overflow-y-auto p-6">
  <div class="flex min-h-full items-center justify-center">
    <section
      class="flex w-full {wide
        ? 'max-w-[560px]'
        : 'max-w-[480px]'} flex-col gap-4 rounded-(--radius-md) border border-border bg-surface p-8"
    >
      <header class="flex flex-col items-center gap-3 text-center">
        <Logo />
        <div class="flex flex-col gap-1">
          {#if step}
            <p class="text-(length:--text-xs) font-semibold text-text-tertiary">{step}</p>
          {/if}
          <h1 class="text-(length:--text-xl) leading-7 font-semibold tracking-(--tracking-tight)">
            {title}
          </h1>
          {#if subtitle}
            <p class="text-(length:--text-sm) text-text-secondary">{subtitle}</p>
          {/if}
        </div>
      </header>
      {@render children()}
    </section>
  </div>
</main>
