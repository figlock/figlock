<script lang="ts">
  import { Alert, Button, Icon, TextField } from "@figlock/ui";
  import { onMount } from "svelte";

  import FolderField from "./FolderField.svelte";
  import PasswordField from "./PasswordField.svelte";
  import RecoverySetup from "./RecoverySetup.svelte";
  import Shell from "./Shell.svelte";
  import {
    cancelCreate,
    checkKitKey,
    copyNewSecretKey,
    createVault,
    defaultFolder,
    errorOf,
    finishCreate,
    recoverySkip,
    recoveryUseDraft,
    saveEmergencyKit,
    type VaultState,
  } from "./vault";

  /**
   * Create a new vault, as on iPhone and Android (FIG-434): a password, the Secret Key, a check that it was saved,
   * then an optional Recovery Key. It lives in FigLock's own folder on this Mac unless the person changes it. Sync
   * and Touch ID are not asked here: sync is turned on in Settings, Touch ID is offered inside the vault.
   */
  type Props = {
    onback: () => void;
    ondone: (s: VaultState) => void;
    /** FigLock's folder already holds a vault: open that one instead. */
    onopenfolder: () => void;
  };
  let { onback, ondone, onopenfolder }: Props = $props();

  let step = $state<"password" | "key" | "verify" | "recovery">("password");
  /** The default folder, and the folder the person changed it to (empty while it is the default). */
  let home = $state<{ path: string; hasVault: boolean } | null>(null);
  let folder = $state("");
  let changing = $state(false);
  let password = $state("");
  let again = $state("");
  let secretKey = $state("");
  let shown = $state(false);
  let kitSaved = $state(false);
  let copied = $state(false);
  let typed = $state("");
  let busy = $state(false);
  let error = $state("");
  /** The person chose to create a Recovery Key and is going through it. */
  let adding = $state(false);
  let fieldError = $state<{ password?: string; again?: string; typed?: string }>({});

  /** The default folder holds a vault and no other folder was picked. */
  const blocked = $derived(home?.hasVault === true && folder === "");

  onMount(async () => {
    try {
      home = await defaultFolder();
    } catch (e) {
      error = errorOf(e).message;
    }
  });

  async function next(e: Event) {
    e.preventDefault();
    error = "";
    fieldError = {};
    if (password.length < 8) {
      fieldError = { password: "Use at least 8 characters." };
      return;
    }
    if (password !== again) {
      fieldError = { again: "The two passwords do not match." };
      return;
    }
    if (!home) return;
    busy = true;
    try {
      secretKey = (await createVault({ path: folder || home.path }, password)).secretKey;
      step = "key";
    } catch (e) {
      error = errorOf(e).message;
    } finally {
      busy = false;
    }
  }

  /** Back from the Secret Key: nothing is written yet, so the vault made in memory is dropped. */
  async function backToPassword() {
    await cancelCreate().catch(() => {});
    secretKey = "";
    typed = "";
    kitSaved = false;
    shown = false;
    copied = false;
    step = "password";
  }

  async function saveKit() {
    error = "";
    try {
      if (await saveEmergencyKit()) kitSaved = true;
    } catch (e) {
      error = errorOf(e).message;
    }
  }

  async function copy() {
    error = "";
    try {
      await copyNewSecretKey();
      copied = true;
    } catch (e) {
      error = errorOf(e).message;
    }
  }

  async function verify(e: Event) {
    e.preventDefault();
    error = "";
    fieldError = {};
    busy = true;
    try {
      if (!(await checkKitKey(typed))) {
        fieldError = {
          typed: "These do not match the end of your Secret Key. Check and try again.",
        };
        return;
      }
      step = "recovery";
    } catch (e) {
      error = errorOf(e).message;
    } finally {
      busy = false;
    }
  }

  /** Write the vault, with the Recovery Key just confirmed or without one. */
  async function create(withKey: boolean) {
    error = "";
    busy = true;
    try {
      if (withKey) await recoveryUseDraft();
      else await recoverySkip(true);
      ondone(await finishCreate(false));
    } catch (e) {
      error = errorOf(e).message;
      adding = false;
    } finally {
      busy = false;
    }
  }
</script>

{#if step === "password"}
  <Shell
    step="Step 1 of 4"
    title="Choose a password"
    subtitle="FigLock can't reset it. Make it long and memorable."
  >
    <form class="flex flex-col gap-4" onsubmit={next}>
      {#if error}<Alert>{error}</Alert>{/if}
      <PasswordField
        bind:value={password}
        error={fieldError.password}
        help={password.length >= 8 ? "Long enough." : "Use at least 8 characters."}
        autocomplete="new-password"
        focus
      />
      <PasswordField
        label="Confirm password"
        bind:value={again}
        error={fieldError.again}
        autocomplete="new-password"
        reveal={false}
      />
      {#if blocked && !changing}
        <Alert tone="warning">
          There is already a vault in FigLock's folder on this Mac. Open it, or choose another
          location for the new one.
        </Alert>
        <div class="flex gap-2">
          <Button onclick={onopenfolder}>Open that vault</Button>
          <Button onclick={() => (changing = true)}>Choose another location</Button>
        </div>
      {:else if changing && home}
        <div
          class="flex flex-col gap-2 rounded-(--radius-sm) border border-border bg-surface-sunken p-3"
          data-testid="location"
        >
          <FolderField
            bind:value={folder}
            label="Vault location"
            help="Only encrypted files are kept here. Turn on sync in Settings to use it on other devices."
          />
          {#if folder === ""}
            <p class="font-mono text-(length:--text-xs) break-all text-text-tertiary">
              Default: {home.path}
            </p>
          {/if}
          <div class="flex gap-2">
            {#if folder !== ""}
              <Button onclick={() => (folder = "")}>Use the default</Button>
            {/if}
            <div class="flex-1"></div>
            <Button onclick={() => (changing = false)}>Done</Button>
          </div>
        </div>
      {:else}
        <p
          class="flex items-center justify-center gap-2 text-(length:--text-xs) text-text-tertiary"
        >
          <Icon name="folder" size={14} />
          <span>{folder ? folder : "Saved on this Mac."}</span>
          <button
            type="button"
            class="text-primary underline-offset-2 hover:underline"
            onclick={() => (changing = true)}
          >
            Change location
          </button>
        </p>
      {/if}
      <div class="flex gap-2">
        <Button onclick={onback}>Back</Button>
        <div class="flex-1"></div>
        <Button variant="primary" type="submit" disabled={busy || !home || blocked}>
          {busy ? "Making your vault..." : "Continue"}
        </Button>
      </div>
    </form>
  </Shell>
{:else if step === "key"}
  <Shell
    step="Step 2 of 4"
    title="Your Secret Key"
    subtitle="You need it, with your password, to add a device."
  >
    <div class="flex flex-col gap-4">
      {#if error}<Alert>{error}</Alert>{/if}
      <Alert tone="warning">
        Shown once. FigLock can't recover it. Keep it somewhere safe, apart from your password.
      </Alert>
      <div class="rounded-(--radius-sm) bg-surface-sunken p-4">
        <p
          class="flex flex-wrap gap-x-3 font-mono text-(length:--text-md) leading-6"
          data-testid="secret-key"
        >
          {#each secretKey.split("-") as group, i (i)}
            <span>{shown ? group : group.replace(/[A-Z0-9]/g, "•")}</span>
          {/each}
        </p>
        <div class="mt-3 flex flex-wrap gap-2">
          <Button onclick={() => (shown = !shown)}>{shown ? "Hide" : "Show"}</Button>
          <Button onclick={copy}>{copied ? "Copied" : "Copy"}</Button>
          <Button onclick={saveKit}>
            {kitSaved ? "Saved. Download again" : "Download Secret Key"}
          </Button>
        </div>
      </div>
      {#if copied}
        <p class="text-(length:--text-xs) text-text-tertiary">The clipboard clears in a moment.</p>
      {/if}
      <div class="flex gap-2">
        <Button onclick={backToPassword}>Back</Button>
        <div class="flex-1"></div>
        <Button variant="primary" disabled={!kitSaved} onclick={() => (step = "verify")}>
          I saved it, continue
        </Button>
      </div>
    </div>
  </Shell>
{:else if step === "verify"}
  <Shell
    step="Step 3 of 4"
    title="Check that you saved it"
    subtitle="Type the last two groups of your Secret Key from your downloaded copy."
  >
    <form class="flex flex-col gap-4" onsubmit={verify}>
      {#if error}<Alert>{error}</Alert>{/if}
      <TextField
        label="Last two groups of your Secret Key"
        bind:value={typed}
        error={fieldError.typed}
        placeholder="XXXX-XXXX"
        mono
        focus
      />
      <div class="flex gap-2">
        <Button onclick={() => (step = "key")}>Back</Button>
        <div class="flex-1"></div>
        <Button variant="primary" type="submit" disabled={busy || typed.trim() === ""}>
          {busy ? "Checking..." : "Continue"}
        </Button>
      </div>
    </form>
  </Shell>
{:else}
  <Shell
    step="Step 4 of 4"
    title={adding ? "Your Recovery Key" : "Set up a Recovery Key"}
    subtitle={adding
      ? "Store it offline, not in this vault. Anyone with it can open your vault."
      : "A way back in if you lose both your password and your Secret Key. You can skip this."}
  >
    {#if adding}
      {#if error}<Alert>{error}</Alert>{/if}
      <RecoverySetup
        autostart
        confirmLabel={busy ? "Creating vault..." : "Create vault"}
        pending={busy}
        onconfirmed={() => create(true)}
        onback={() => (adding = false)}
      />
    {:else}
      <div class="flex flex-col gap-3">
        {#if error}<Alert>{error}</Alert>{/if}
        <Button variant="primary" block onclick={() => (adding = true)} disabled={busy}>
          Create a Recovery Key
        </Button>
        <Button block onclick={() => create(false)} disabled={busy}>
          {busy ? "Creating vault..." : "Skip for now"}
        </Button>
        <p class="text-center text-(length:--text-xs) text-text-tertiary">
          You can turn it on later in Settings.
        </p>
        <div class="flex gap-2">
          <Button onclick={() => (step = "verify")} disabled={busy}>Back</Button>
        </div>
      </div>
    {/if}
  </Shell>
{/if}
