<script lang="ts">
  import { Alert, Button, Icon } from "@figlock/ui";
  import { onMount } from "svelte";

  import {
    openAutofillSettings,
    turnAutofillOff,
    turnAutofillOn,
    vaultState,
    type VaultState,
  } from "./vault";
  import { failure, getWorkspace } from "./workspace";

  const w = getWorkspace();

  type Props = {
    /** The newest vault state any Settings panel got back, so a change here shows in its sibling. */
    latest?: VaultState | null;
    onstate?: (s: VaultState) => void;
  };
  let { latest = null, onstate }: Props = $props();

  let info = $state<Pick<VaultState, "touchAvailable" | "autofill" | "phase"> | null>(null);
  let busy = $state(false);
  let error = $state("");
  /** A state with no AutoFill part (an older core) reads as off and unavailable. */
  const autofill = $derived(info?.autofill ?? { available: false, on: false, published: false });

  async function load() {
    try {
      info = await vaultState();
    } catch (e) {
      error = failure(w, e);
    }
  }

  async function change(turnOn: boolean) {
    busy = true;
    error = "";
    try {
      const next = await (turnOn ? turnAutofillOn() : turnAutofillOff());
      info = next;
      onstate?.(next);
    } catch (e) {
      error = failure(w, e);
    } finally {
      busy = false;
    }
  }

  async function openSystemSettings() {
    try {
      await openAutofillSettings();
    } catch (e) {
      error = failure(w, e);
    }
  }

  $effect(() => {
    if (latest) info = latest;
  });

  onMount(load);
</script>

{#if info?.touchAvailable}
  <section aria-labelledby="autofill-title" class="grid gap-3">
    <h3 id="autofill-title" class="font-semibold">AutoFill in Safari and other apps</h3>
    <div class="flex items-center gap-3 rounded-(--radius-md) border border-border bg-surface p-3">
      <Icon name="key" class={autofill.on ? "text-success" : "text-text-tertiary"} />
      <div class="min-w-0 flex-1">
        {#if autofill.on}
          <p class="font-medium">On</p>
          <p class="text-(length:--text-sm) text-text-secondary" data-testid="autofill-state">
            Safari and other apps can fill your logins. Touch ID confirms each one. Switch FigLock
            on once under AutoFill &amp; Passwords in System Settings.
          </p>
        {:else if autofill.available}
          <p class="font-medium">Off</p>
          <p class="text-(length:--text-sm) text-text-secondary" data-testid="autofill-state">
            Fill logins in Safari and other apps. This keeps an encrypted copy of your vault where
            the AutoFill extension can read it, and only Touch ID opens it.
          </p>
        {:else}
          <p class="font-medium">Off</p>
          <p class="text-(length:--text-sm) text-text-secondary" data-testid="autofill-state">
            Turn on Touch ID first: AutoFill unlocks with it.
          </p>
        {/if}
      </div>
      <div class="flex gap-2">
        {#if autofill.on}
          <Button onclick={openSystemSettings}>Open System Settings</Button>
          <Button onclick={() => change(false)} disabled={busy}>Turn off AutoFill</Button>
        {:else}
          <Button
            onclick={() => change(true)}
            disabled={busy || !autofill.available || info.phase !== "unlocked"}
          >
            {busy ? "Turning on..." : "Turn on AutoFill"}
          </Button>
        {/if}
      </div>
    </div>
    {#if error}<Alert>{error}</Alert>{/if}
  </section>
{/if}
