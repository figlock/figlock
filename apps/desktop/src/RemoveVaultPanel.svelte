<script lang="ts">
  import { Alert, Button, ConfirmDialog, Icon } from "@figlock/ui";

  import DeleteEverywhereDialog from "./DeleteEverywhereDialog.svelte";
  import { deleteVaultEverywhere, errorOf, removeVaultFromMac } from "./vault";
  import { getWorkspace } from "./workspace";

  const { sync, relock } = getWorkspace();

  let confirming = $state<"" | "here" | "everywhere">("");
  let busy = $state(false);
  let error = $state("");

  const places = $derived((sync.view?.remotes ?? []).map((r) => r.name));

  async function removeHere() {
    confirming = "";
    error = "";
    busy = true;
    try {
      await removeVaultFromMac(true);
      relock();
    } catch (e) {
      error = errorOf(e).message;
      busy = false;
    }
  }
</script>

<div class="grid gap-3">
  {#if error}<Alert>{error}</Alert>{/if}
  <div
    class="flex flex-wrap items-center gap-3 rounded-(--radius-md) border border-border bg-surface p-3"
  >
    <Icon name="laptop" class="text-text-tertiary" />
    <div class="min-w-0 flex-1">
      <p class="font-medium">Remove from this Mac</p>
      <p class="text-(length:--text-sm) text-text-secondary">
        This Mac forgets the vault, its keys and Touch ID. The vault stays in your sync places and
        on your other devices. To add it again you need your Secret Key and password.
      </p>
    </div>
    <Button onclick={() => (confirming = "here")} disabled={busy}>Remove from this Mac</Button>
  </div>
  <div
    class="flex flex-wrap items-center gap-3 rounded-(--radius-md) border border-danger/40 bg-surface p-3"
  >
    <Icon name="trash" class="text-danger" />
    <div class="min-w-0 flex-1">
      <p class="font-medium">Delete everywhere</p>
      <p class="text-(length:--text-sm) text-text-secondary">
        Permanently deletes the vault from this Mac, Google Drive, iCloud Drive and every sync
        folder, and signs out of Google. It cannot be undone.
      </p>
    </div>
    <Button onclick={() => (confirming = "everywhere")} disabled={busy}>Delete everywhere</Button>
  </div>
</div>

{#if confirming === "here"}
  <ConfirmDialog
    title="Remove this vault from this Mac?"
    body="This removes the vault, its keys and Touch ID from this Mac. Your synced copies and your other devices are not touched. To add it again you need your Secret Key and password."
    confirm="Remove from this Mac"
    danger
    onconfirm={removeHere}
    oncancel={() => (confirming = "")}
  />
{:else if confirming === "everywhere"}
  <DeleteEverywhereDialog
    {places}
    ondelete={async (phrase) => {
      await deleteVaultEverywhere(phrase);
      confirming = "";
      relock();
    }}
    oncancel={() => (confirming = "")}
  />
{/if}
