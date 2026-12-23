<script lang="ts">
  import { Alert, Button, Icon, TextField } from "@figlock/ui";
  import { onDestroy, onMount } from "svelte";

  import DriveSignIn from "./DriveSignIn.svelte";
  import PasswordField from "./PasswordField.svelte";
  import Shell from "./Shell.svelte";
  import SourceTile from "./SourceTile.svelte";
  import { StorageChoice } from "./storage.svelte";
  import {
    chooseFolder,
    errorOf,
    joinAnswered,
    joinCancel,
    joinFinish,
    joinStart,
    type Storage,
    type VaultState,
  } from "./vault";

  /**
   * Pair this Mac with a device that already has the vault (FIG-434): pick where the vault is kept, enter the
   * invite code and password together, and the Mac goes into the vault as soon as the other device approves.
   */
  type Props = { onback: () => void; ondone: (s: VaultState) => void };
  let { onback, ondone }: Props = $props();

  const POLL_MS = 2000;

  type Step = "where" | "signin" | "icloud" | "code" | "waiting" | "password";
  let step = $state<Step>("where");
  const storage = new StorageChoice();
  let source = $state<{ value: Storage; title: string; detail: string } | null>(null);
  let code = $state("");
  let fingerprint = $state("");
  let password = $state("");
  let busy = $state(false);
  let error = $state("");
  let fieldError = $state<{ code?: string; password?: string }>({});
  let timer: ReturnType<typeof setInterval> | undefined;

  const stop = () => {
    clearInterval(timer);
    timer = undefined;
  };
  onDestroy(stop);
  onMount(() => void storage.refresh());

  const linkClass = "text-(length:--text-sm) text-primary underline-offset-2 hover:underline";

  function useDrive() {
    source = { value: { drive: true }, title: "Google Drive", detail: "Signed in to Google" };
    step = storage.drive?.signedIn ? "code" : "signin";
  }

  function useIcloud() {
    source = { value: { icloud: true }, title: "iCloud Drive", detail: "iCloud Drive › FigLock" };
    step = storage.icloud?.ready ? "code" : "icloud";
  }

  async function useFolder() {
    const picked = await chooseFolder();
    if (!picked) return;
    source = { value: { path: picked }, title: "A folder on this Mac", detail: picked };
    step = "code";
  }

  // Signing in finishes on its own in the browser: move on as soon as Google answers.
  $effect(() => {
    if (step === "signin" && storage.drive?.signedIn) step = "code";
    if (step === "icloud" && storage.icloud?.ready) step = "code";
  });

  async function request(e: Event) {
    e.preventDefault();
    error = "";
    fieldError = {};
    if (!code.trim()) fieldError.code = "Enter the invite code shown on your other device.";
    if (!password) fieldError.password = "Enter your password.";
    if (fieldError.code || fieldError.password || !source) return;
    busy = true;
    try {
      fingerprint = await joinStart(source.value, code);
      step = "waiting";
      timer = setInterval(async () => {
        try {
          if (await joinAnswered()) {
            stop();
            await finish();
          }
        } catch (e) {
          stop();
          error = errorOf(e).message;
          step = "code";
        }
      }, POLL_MS);
    } catch (e) {
      const err = errorOf(e);
      if (err.code === "invite") fieldError.code = err.message;
      else error = err.message;
    } finally {
      busy = false;
    }
  }

  /** The other device approved: the password typed with the code opens the vault. */
  async function finish(e?: Event) {
    e?.preventDefault();
    error = "";
    fieldError = {};
    if (!password) {
      fieldError.password = "Enter your password.";
      step = "password";
      return;
    }
    busy = true;
    try {
      ondone(await joinFinish(password, false));
    } catch (e) {
      const err = errorOf(e);
      if (err.code === "wrong_credentials") fieldError.password = err.message;
      else error = err.message;
      step = "password";
    } finally {
      busy = false;
    }
  }

  async function cancel() {
    stop();
    await joinCancel().catch(() => {});
    step = "code";
  }
</script>

{#if step === "where"}
  <Shell
    wide
    step="Join an existing vault"
    title="Pair this Mac"
    subtitle="Where is your vault kept? Pairing goes through it."
  >
    <div class="flex flex-col gap-3">
      <div class="grid gap-3 {storage.icloud?.available ? 'grid-cols-2' : 'grid-cols-1'}">
        <SourceTile
          icon="cloud"
          title="Google Drive"
          detail="You'll sign in to Google next."
          testid="pair-drive"
          onclick={useDrive}
        />
        {#if storage.icloud?.available}
          <SourceTile
            icon="cloud"
            title="iCloud Drive"
            detail="Uses iCloud Drive on this Mac."
            testid="pair-icloud"
            onclick={useIcloud}
          />
        {/if}
      </div>
      <div class="flex items-center gap-2">
        <Button onclick={onback}>Back</Button>
        <div class="flex-1"></div>
        <button type="button" class={linkClass} onclick={useFolder}>A folder on this Mac</button>
      </div>
    </div>
  </Shell>
{:else if step === "signin"}
  <Shell
    title="Sign in to Google Drive"
    subtitle="Pairing goes through FigLock's hidden folder in your Drive. It can't see anything else."
  >
    <DriveSignIn {storage} onback={() => (step = "where")} />
  </Shell>
{:else if step === "icloud"}
  <Shell
    title="Turn on iCloud Drive"
    subtitle="Pairing goes through FigLock's folder in iCloud Drive."
  >
    <div class="flex flex-col gap-4">
      {#if storage.icloud?.help}<Alert tone="warning">{storage.icloud.help}</Alert>{/if}
      <Button variant="primary" block onclick={() => storage.refresh()}>Check again</Button>
      <div class="flex gap-2"><Button onclick={() => (step = "where")}>Back</Button></div>
    </div>
  </Shell>
{:else if step === "code" && source}
  <Shell
    step="Join an existing vault"
    title="Enter the invite code"
    subtitle="On your other device, choose Settings, Devices, Add device."
  >
    <form class="flex flex-col gap-4" onsubmit={request}>
      {#if error}<Alert>{error}</Alert>{/if}
      <div class="flex items-center gap-3 rounded-(--radius-sm) border border-border p-3">
        <span
          class="grid size-9 flex-none place-items-center rounded-(--radius-xs) bg-primary-subtle text-primary"
        >
          <Icon name={source.value.path ? "folder" : "cloud"} />
        </span>
        <div class="flex min-w-0 flex-col">
          <span class="font-semibold">{source.title}</span>
          <span class="text-(length:--text-xs) break-all text-text-tertiary">
            {source.detail} ·
            <button
              type="button"
              class="text-primary underline-offset-2 hover:underline"
              onclick={() => (step = "where")}>Change</button
            >
          </span>
        </div>
      </div>
      <TextField
        label="Invite code"
        bind:value={code}
        error={fieldError.code}
        placeholder="XXXX-XXXX-XXXX-XXXX-XXXX"
        mono
        focus
      />
      <PasswordField bind:value={password} error={fieldError.password} />
      <div class="flex gap-2">
        <Button onclick={() => (step = "where")}>Back</Button>
        <div class="flex-1"></div>
        <Button variant="primary" type="submit" disabled={busy}>
          {busy ? "Sending..." : "Request to join"}
        </Button>
      </div>
    </form>
  </Shell>
{:else if step === "waiting"}
  <Shell
    title="Approve on your other device"
    subtitle="Check that it shows the same code before you approve."
  >
    <div class="flex flex-col gap-4">
      {#if error}<Alert>{error}</Alert>{/if}
      <div class="rounded-(--radius-sm) bg-surface-sunken p-4 text-center">
        <p class="font-mono text-(length:--text-lg) tracking-wider" data-testid="fingerprint">
          {fingerprint}
        </p>
      </div>
      <p class="text-center text-(length:--text-xs) text-text-tertiary" role="status">
        {busy ? "Opening your vault..." : "Waiting for approval. No time limit."}
      </p>
      <div class="flex gap-2"><Button onclick={cancel} disabled={busy}>Cancel</Button></div>
    </div>
  </Shell>
{:else}
  <Shell title="This Mac is approved" subtitle="Enter your password to open the vault.">
    <form class="flex flex-col gap-4" onsubmit={finish}>
      {#if error}<Alert>{error}</Alert>{/if}
      <PasswordField bind:value={password} error={fieldError.password} focus />
      <Button variant="primary" type="submit" block disabled={busy}>
        {busy ? "Opening..." : "Open vault"}
      </Button>
    </form>
  </Shell>
{/if}
