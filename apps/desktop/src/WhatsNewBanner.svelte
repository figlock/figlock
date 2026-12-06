<script lang="ts">
  import { Button, Icon } from "@figlock/ui";
  import { onMount } from "svelte";

  import { decide, lastSeenVersion, notesFor, rememberVersion } from "./whatsNew";
  import { vaultState } from "./vault";

  type Props = {
    /** Test seam: the running version, the notes and what was last seen. */
    version?: string;
    notes?: string[];
    lastSeen?: string | null;
  };
  const props: Props = $props();

  let version = $state("");
  let notes = $state<string[]>([]);
  let visible = $state(false);

  onMount(async () => {
    try {
      const running = props.version ?? (await vaultState()).version;
      const found = props.notes ?? notesFor(running);
      const last = props.lastSeen === undefined ? lastSeenVersion() : props.lastSeen;
      const action = decide(running, last, found.length > 0);
      if (action === "record") rememberVersion(running);
      if (action === "show") {
        version = running;
        notes = found;
        visible = true;
      }
    } catch {
      // The card is an extra: a window that cannot read its version shows none.
    }
  });

  function dismiss() {
    rememberVersion(version);
    visible = false;
  }
</script>

{#if visible}
  <div class="border-b border-border bg-surface px-4 py-3" data-testid="whats-new">
    <section aria-label="What is new" class="mx-auto flex max-w-190 items-start gap-3">
      <Icon name="info" class="mt-0.5 flex-none text-primary" />
      <div class="min-w-0 flex-1">
        <p class="font-medium">FigLock is now {version}</p>
        <p class="text-(length:--text-sm) text-text-secondary">Here is what changed.</p>
        <ul class="mt-2 grid list-disc gap-1 pl-5 text-(length:--text-sm)">
          {#each notes as note (note)}<li>{note}</li>{/each}
        </ul>
      </div>
      <Button onclick={dismiss}>Got it</Button>
    </section>
  </div>
{/if}
