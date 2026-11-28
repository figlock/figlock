<script lang="ts">
  import { Alert, Button, TextField } from "@figlock/ui";

  import { DELETE_VAULT_PHRASE, errorOf } from "./vault";

  type Props = {
    /** Where the vault is stored besides this Mac, by name: "Google Drive", "iCloud Drive", a folder. */
    places: string[];
    /** Resolves when the vault is gone; a rejection is shown in the dialog. */
    ondelete: (confirmation: string) => Promise<void>;
    oncancel: () => void;
  };
  let { places, ondelete, oncancel }: Props = $props();

  const titleId = $props.id();
  let dialog = $state<HTMLDialogElement>();
  let typed = $state("");
  let busy = $state(false);
  let error = $state("");

  /** The button stays off until the phrase is right, so a click is never the whole confirmation. */
  const ready = $derived(typed.trim().toLowerCase() === DELETE_VAULT_PHRASE.toLowerCase());

  $effect(() => {
    dialog?.showModal();
  });

  async function submit(e: Event) {
    e.preventDefault();
    if (!ready || busy) return;
    error = "";
    busy = true;
    try {
      await ondelete(typed);
    } catch (e) {
      error = errorOf(e).message;
      busy = false;
    }
  }
</script>

<dialog
  bind:this={dialog}
  aria-labelledby={titleId}
  oncancel={(e) => {
    e.preventDefault();
    if (!busy) oncancel();
  }}
  class="m-auto w-[calc(100vw-2rem)] max-w-120 rounded-(--radius-lg) border border-border bg-surface-raised p-0 text-text shadow-xl"
>
  <form class="flex flex-col gap-4 p-6" onsubmit={submit}>
    <div class="flex flex-col gap-2">
      <h2 id={titleId} class="text-(length:--text-md) leading-6 font-semibold">
        Delete this vault everywhere?
      </h2>
      <p class="text-text-secondary">
        This permanently deletes the vault and every item in it. It cannot be undone, and FigLock
        cannot get it back.
      </p>
      <ul class="list-disc pl-5 text-text-secondary">
        <li>Deleted from this Mac.</li>
        {#each places as place (place)}
          <li>Deleted from {place}.</li>
        {/each}
        <li>This Mac forgets its keys, the Secret Key and Touch ID, and signs out of Google.</li>
        <li>
          Your other devices will find the vault missing. Any that still has a copy can upload it
          again, but only after asking its owner.
        </li>
        <li>Your Google account and its other files are not touched.</li>
      </ul>
      <p class="text-text-secondary">
        To keep the vault in your sync places and on your other devices, cancel and choose Remove
        from this Mac instead.
      </p>
    </div>
    {#if error}<Alert>{error}</Alert>{/if}
    <TextField
      label={`Type "${DELETE_VAULT_PHRASE}" to confirm`}
      bind:value={typed}
      disabled={busy}
      focus
    />
    <div class="grid grid-cols-2 gap-2">
      <Button onclick={oncancel} disabled={busy}>Cancel</Button>
      <button
        type="submit"
        disabled={!ready || busy}
        class="inline-flex h-(--control-height-md) items-center justify-center rounded-(--radius-sm) bg-danger px-4 text-(length:--text-sm) font-medium text-text-on-primary transition-colors duration-(--duration-fast) hover:brightness-90 disabled:opacity-60"
      >
        {busy ? "Deleting..." : "Delete everywhere"}
      </button>
    </div>
  </form>
</dialog>
