<script lang="ts">
  import { Alert, Button } from "@figlock/ui";

  import type { StorageChoice } from "./storage.svelte";

  /** Sign in to Google before a vault is read from Drive (FIG-434). The parent moves on once signed in. */
  type Props = { storage: StorageChoice; onback: () => void };
  let { storage, onback }: Props = $props();
</script>

<div class="flex flex-col gap-4" data-testid="drive-sign-in">
  {#if storage.drive === null}
    <p class="text-center text-text-secondary">Checking Google Drive...</p>
  {:else if !storage.drive.canSignIn}
    <Alert tone="warning">
      This build of FigLock cannot sign in to Google. Install a release build, or open the vault
      from a folder.
    </Alert>
  {:else if storage.signingIn}
    <p class="text-center text-text-secondary">
      Your browser opened Google. Come back here when you have signed in.
    </p>
  {:else}
    <Button variant="primary" block onclick={() => storage.signIn()}>Continue with Google</Button>
  {/if}
  {#if storage.notRevoked}
    <Alert tone="warning">
      Signed out on this Mac, but Google could not be reached. To be sure FigLock has no access,
      remove it under Google Account, Security, Third-party access.
    </Alert>
  {/if}
  {#if storage.signInError}<Alert>{storage.signInError}</Alert>{/if}
  <div class="flex gap-2">
    {#if storage.signingIn}
      <Button onclick={() => storage.cancelSignIn()}>Cancel</Button>
    {:else}
      <Button onclick={onback}>Back</Button>
    {/if}
  </div>
</div>
