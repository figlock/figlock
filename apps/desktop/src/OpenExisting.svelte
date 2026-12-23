<script lang="ts">
  import { Alert, Button } from "@figlock/ui";
  import { onMount } from "svelte";

  import DriveSignIn from "./DriveSignIn.svelte";
  import Join from "./Join.svelte";
  import Shell from "./Shell.svelte";
  import SourceTile from "./SourceTile.svelte";
  import { StorageChoice } from "./storage.svelte";
  import VaultForm from "./VaultForm.svelte";
  import { chooseFolder, defaultFolder, errorOf, type Storage, type VaultState } from "./vault";

  /**
   * Open an existing vault, laid out like iPhone and iPad (FIG-434): join by pairing, Google Drive or iCloud Drive,
   * with a folder on this Mac as a quieter link. Opening from Drive or iCloud leaves sync on.
   */
  type Props = {
    /** Where to begin: the choice, or straight into pairing or a folder. */
    start?: "choose" | "pair" | "folder";
    onback: () => void;
    ondone: (s: VaultState) => void;
    onforgot: (storage: Storage) => void;
  };
  let { start = "choose", onback, ondone, onforgot }: Props = $props();

  type Stage = "choose" | "pair" | "drive" | "icloud" | "folder";
  // svelte-ignore state_referenced_locally
  let stage = $state<Stage>(start === "folder" ? "choose" : start);
  const storage = new StorageChoice();
  /** The folder being opened, and whether it is FigLock's own folder on this Mac. */
  let folder = $state<{ path: string; isDefault: boolean } | null>(null);
  let error = $state("");

  const DRIVE: Storage = { drive: true };
  const ICLOUD: Storage = { icloud: true };
  const folderStorage = $derived<Storage>({ path: folder?.path ?? "" });

  onMount(() => {
    void storage.refresh();
    if (start === "folder") void openFolder();
  });

  /** FigLock's folder when it holds a vault, otherwise the folder picker straight away. */
  async function openFolder() {
    error = "";
    try {
      const home = await defaultFolder();
      if (home.hasVault) {
        folder = { path: home.path, isDefault: true };
        stage = "folder";
        return;
      }
    } catch (e) {
      error = errorOf(e).message;
      return;
    }
    await pickFolder();
  }

  async function pickFolder() {
    const picked = await chooseFolder();
    if (!picked) return;
    folder = { path: picked, isDefault: false };
    stage = "folder";
  }

  async function useAnotherAccount() {
    await storage.signOut();
  }

  const icloudReady = $derived(storage.icloud?.ready === true);
</script>

{#if stage === "pair"}
  <Join onback={() => (stage = "choose")} {ondone} />
{:else if stage === "drive"}
  <Shell
    title={storage.drive?.signedIn ? "Open your vault" : "Sign in to Google Drive"}
    subtitle={storage.drive?.signedIn
      ? undefined
      : "FigLock keeps the encrypted vault in its own hidden folder. It can't see anything else in your Drive."}
  >
    {#if storage.drive?.signedIn}
      {#if storage.signInError}<div class="mb-4"><Alert>{storage.signInError}</Alert></div>{/if}
      <VaultForm
        storage={DRIVE}
        foundTitle="Found your vault in Google Drive"
        change={{ label: "Use another account", run: useAnotherAccount }}
        onback={() => (stage = "choose")}
        {ondone}
        {onforgot}
      >
        {#snippet missing()}
          <button
            type="button"
            class="text-(length:--text-sm) text-primary underline-offset-2 hover:underline"
            onclick={useAnotherAccount}>Use another account</button
          >
        {/snippet}
      </VaultForm>
    {:else}
      <DriveSignIn {storage} onback={() => (stage = "choose")} />
    {/if}
  </Shell>
{:else if stage === "icloud"}
  <Shell title="Open your vault">
    {#if storage.icloud === null}
      <p class="text-center text-text-secondary">Checking iCloud Drive...</p>
    {:else if !icloudReady}
      <div class="flex flex-col gap-4">
        <Alert tone="warning">{storage.icloud.help}</Alert>
        <Button variant="primary" block onclick={() => storage.refresh()}>Check again</Button>
        <div class="flex gap-2"><Button onclick={() => (stage = "choose")}>Back</Button></div>
      </div>
    {:else}
      <VaultForm
        storage={ICLOUD}
        foundTitle="Found your vault in iCloud Drive"
        foundDetail="iCloud Drive › FigLock"
        onback={() => (stage = "choose")}
        {ondone}
        {onforgot}
      >
        {#snippet missing()}
          <button
            type="button"
            class="text-(length:--text-sm) text-primary underline-offset-2 hover:underline"
            onclick={pickFolder}>Choose a folder instead</button
          >
        {/snippet}
      </VaultForm>
    {/if}
  </Shell>
{:else if stage === "folder" && folder}
  <Shell title="Open your vault">
    <VaultForm
      storage={folderStorage}
      foundTitle={folder.isDefault ? "Found a vault on this Mac" : "Found a vault in that folder"}
      foundDetail={folder.isDefault ? "In FigLock's folder" : folder.path}
      change={{ label: "Choose another folder", run: pickFolder }}
      onback={() => (stage = "choose")}
      {ondone}
      {onforgot}
    >
      {#snippet missing()}
        <button
          type="button"
          class="text-(length:--text-sm) text-primary underline-offset-2 hover:underline"
          onclick={pickFolder}>Choose another folder</button
        >
      {/snippet}
    </VaultForm>
  </Shell>
{:else}
  <Shell wide title="Open an existing vault" subtitle="Choose how your vault gets to this Mac.">
    <div class="flex flex-col gap-3">
      {#if error}<Alert>{error}</Alert>{/if}
      <SourceTile
        large
        icon="laptop"
        title="Join by pairing"
        detail="Enter a code from a device that already has your vault."
        testid="source-pair"
        onclick={() => (stage = "pair")}
      />
      <div class="grid gap-3 {storage.icloud?.available ? 'grid-cols-2' : 'grid-cols-1'}">
        <SourceTile
          icon="cloud"
          title="Google Drive"
          detail="Open the vault saved there."
          testid="source-drive"
          onclick={() => (stage = "drive")}
        />
        {#if storage.icloud?.available}
          <SourceTile
            icon="cloud"
            title="iCloud Drive"
            detail="Open the vault in your iCloud Drive."
            testid="source-icloud"
            onclick={() => {
              void storage.refresh();
              stage = "icloud";
            }}
          />
        {/if}
      </div>
      <div class="flex items-center gap-2">
        <Button onclick={onback}>Back</Button>
        <div class="flex-1"></div>
        <button
          type="button"
          class="text-(length:--text-sm) text-primary underline-offset-2 hover:underline"
          onclick={openFolder}
        >
          Open from a folder on this Mac
        </button>
      </div>
    </div>
  </Shell>
{/if}
