<script lang="ts">
  import { Alert, Button, Icon } from "@figlock/ui";
  import { onDestroy } from "svelte";

  import {
    errorOf,
    forgetSetupKey,
    openAutofillSettings,
    turnAutofillOn,
    turnTouchIdOnAfterSetup,
    type VaultState,
  } from "./vault";

  /**
   * Shown once, right after onboarding (FIG-434): turn on Touch ID and AutoFill without a trip to Settings. Each
   * row is there only while it is off. Touch ID uses the key the setup still holds, so no password is asked; closing the prompt drops that key.
   */
  type Props = { vault: VaultState; onstate: (s: VaultState) => void; ondone: () => void };
  let { vault, onstate, ondone }: Props = $props();

  const titleId = $props.id();
  let dialog = $state<HTMLDialogElement>();
  let busy = $state<"" | "touch" | "autofill">("");
  let error = $state("");
  /** What was turned on here, so its row says On instead of disappearing. */
  let turned = $state({ touch: false, autofill: false });

  // Fixed when the prompt opens, so a row that was turned on here stays and says On.
  // svelte-ignore state_referenced_locally
  const showTouch = vault.touchAvailable && !vault.quickUnlock;
  // svelte-ignore state_referenced_locally
  const showAutofill = vault.touchAvailable && !vault.autofill.on;

  $effect(() => {
    dialog?.showModal();
  });

  async function touch() {
    busy = "touch";
    error = "";
    try {
      onstate(await turnTouchIdOnAfterSetup());
      turned.touch = true;
    } catch (e) {
      error = errorOf(e).message;
    } finally {
      busy = "";
    }
  }

  async function autofill() {
    busy = "autofill";
    error = "";
    try {
      onstate(await turnAutofillOn());
      turned.autofill = true;
      // The extension still has to be switched on once in System Settings.
      await openAutofillSettings().catch(() => {});
    } catch (e) {
      error = errorOf(e).message;
    } finally {
      busy = "";
    }
  }

  onDestroy(() => {
    forgetSetupKey().catch(() => {});
  });

  function close() {
    dialog?.close();
    ondone();
  }
</script>

<dialog
  bind:this={dialog}
  aria-labelledby={titleId}
  oncancel={close}
  class="m-auto w-[calc(100vw-2rem)] max-w-110 rounded-(--radius-lg) border border-border bg-surface-raised p-6 text-text shadow-xl"
>
  <div class="flex flex-col gap-4">
    <div class="flex flex-col gap-1">
      <h2 id={titleId} class="text-(length:--text-lg) font-semibold">Finish setting up this Mac</h2>
      <p class="text-(length:--text-sm) text-text-secondary">
        Two quick things. You can change both later in Settings.
      </p>
    </div>
    {#if error}<Alert>{error}</Alert>{/if}
    {#if showTouch}
      <div
        class="flex items-center gap-3 rounded-(--radius-sm) border border-border p-3"
        data-testid="setup-touch-id"
      >
        <span
          class="grid size-9 flex-none place-items-center rounded-(--radius-xs) bg-primary-subtle text-primary"
        >
          <Icon name="fingerprint" size={20} />
        </span>
        <div class="flex min-w-0 flex-1 flex-col">
          <span class="font-semibold">Unlock with Touch ID</span>
          <span class="text-(length:--text-xs) text-text-tertiary">
            Your fingerprint instead of your password.
          </span>
        </div>
        {#if turned.touch}
          <span class="text-(length:--text-sm) font-semibold text-success">On</span>
        {:else}
          <Button variant="primary" onclick={touch} disabled={busy !== ""}>
            {busy === "touch" ? "Turning on..." : "Turn on"}
          </Button>
        {/if}
      </div>
    {/if}
    {#if showAutofill}
      <div
        class="flex items-center gap-3 rounded-(--radius-sm) border border-border p-3"
        data-testid="setup-autofill"
      >
        <span
          class="grid size-9 flex-none place-items-center rounded-(--radius-xs) bg-primary-subtle text-primary"
        >
          <Icon name="key" size={20} />
        </span>
        <div class="flex min-w-0 flex-1 flex-col">
          <span class="font-semibold">AutoFill passwords</span>
          <span class="text-(length:--text-xs) text-text-tertiary">
            {vault.autofill.available || turned.autofill
              ? "Fill logins in Safari and other apps."
              : "Fill logins in Safari and other apps. Needs Touch ID."}
          </span>
        </div>
        {#if turned.autofill}
          <span class="text-(length:--text-sm) font-semibold text-success">On</span>
        {:else}
          <Button
            variant={vault.autofill.available ? "primary" : "secondary"}
            onclick={autofill}
            disabled={busy !== "" || !vault.autofill.available}
          >
            {busy === "autofill" ? "Turning on..." : "Turn on"}
          </Button>
        {/if}
      </div>
    {/if}
    <div class="flex justify-end">
      <Button onclick={close}>{turned.touch || turned.autofill ? "Done" : "Not now"}</Button>
    </div>
  </div>
</dialog>
