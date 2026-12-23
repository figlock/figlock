<script lang="ts">
  import { Alert, Button, Icon, SecretKeyField } from "@figlock/ui";
  import type { Snippet } from "svelte";

  import PasswordField from "./PasswordField.svelte";
  import { errorOf, findVault, openExisting, type Storage, type VaultState } from "./vault";

  /**
   * Open a vault that is already in `storage` (FIG-434): look for it first, then ask for the Secret Key and
   * password. Touch ID is not asked here; the vault offers it once it is open.
   */
  type Props = {
    storage: Storage;
    /** Where the vault was found, in words: "Found your vault in Google Drive". */
    foundTitle: string;
    foundDetail?: string;
    /** A small link beside the place: use another account, choose another folder. */
    change?: { label: string; run: () => void };
    /** What to offer when nothing is there, besides Try again. */
    missing?: Snippet;
    onback: () => void;
    ondone: (s: VaultState) => void;
    /** "Forgot your password?": recover with the Recovery Key from the same place. */
    onforgot: (storage: Storage) => void;
  };
  let { storage, foundTitle, foundDetail, change, missing, onback, ondone, onforgot }: Props =
    $props();

  let look = $state<"looking" | "found" | "missing">("looking");
  let lookError = $state("");
  let secretKey = $state("");
  let password = $state("");
  let busy = $state(false);
  let error = $state("");
  let fieldError = $state<{ key?: string; password?: string }>({});

  async function lookup() {
    look = "looking";
    lookError = "";
    try {
      look = (await findVault(storage)) ? "found" : "missing";
    } catch (e) {
      lookError = errorOf(e).message;
      look = "missing";
    }
  }

  $effect(() => {
    void storage;
    void lookup();
  });

  async function submit(e: Event) {
    e.preventDefault();
    error = "";
    fieldError = {};
    if (secretKey.split("-").length !== 9 || secretKey.split("-").some((g) => g.length === 0)) {
      fieldError.key = "This Secret Key looks incomplete. It has eight groups after FL1.";
    }
    if (!password) fieldError.password = "Enter your password.";
    if (fieldError.key || fieldError.password) return;
    busy = true;
    try {
      ondone(await openExisting(storage, password, secretKey, false));
    } catch (e) {
      const err = errorOf(e);
      if (err.code === "bad_secret_key") fieldError.key = err.message;
      else error = err.message;
    } finally {
      busy = false;
    }
  }
</script>

{#if look === "looking"}
  <div class="flex flex-col gap-4">
    <p class="text-center text-text-secondary" role="status">Looking for your vault...</p>
    <div class="flex gap-2"><Button onclick={onback}>Back</Button></div>
  </div>
{:else if look === "missing"}
  <div class="flex flex-col gap-4">
    <Alert tone="warning">{lookError || "There is no FigLock vault here."}</Alert>
    <Button variant="primary" block onclick={lookup}>Try again</Button>
    <div class="flex items-center gap-2">
      <Button onclick={onback}>Back</Button>
      <div class="flex-1"></div>
      {@render missing?.()}
    </div>
  </div>
{:else}
  <form class="flex flex-col gap-4" onsubmit={submit}>
    {#if error}<Alert>{error}</Alert>{/if}
    <div
      class="flex items-center gap-3 rounded-(--radius-sm) border border-border p-3"
      data-testid="found"
    >
      <span
        class="grid size-9 flex-none place-items-center rounded-(--radius-xs) bg-success-subtle"
      >
        <Icon name="check" class="text-success" />
      </span>
      <div class="flex min-w-0 flex-col">
        <span class="font-semibold">{foundTitle}</span>
        <span class="text-(length:--text-xs) break-all text-text-tertiary">
          {#if foundDetail}{foundDetail}{/if}{#if foundDetail && change}{" · "}{/if}{#if change}
            <button
              type="button"
              class="text-primary underline-offset-2 hover:underline"
              onclick={change.run}>{change.label}</button
            >
          {/if}
        </span>
      </div>
    </div>
    <SecretKeyField
      bind:value={secretKey}
      error={fieldError.key}
      help="From your downloaded Secret Key. You can paste the whole key into any box."
    />
    <div class="flex flex-col gap-1">
      <PasswordField bind:value={password} error={fieldError.password} />
      <div class="text-right">
        <button
          type="button"
          class="text-(length:--text-xs) text-primary underline-offset-2 hover:underline"
          onclick={() => onforgot(storage)}
        >
          Forgot your password?
        </button>
      </div>
    </div>
    <div class="flex gap-2">
      <Button onclick={onback}>Back</Button>
      <div class="flex-1"></div>
      <Button variant="primary" type="submit" disabled={busy}>
        {busy ? "Opening..." : "Open vault"}
      </Button>
    </div>
  </form>
{/if}
