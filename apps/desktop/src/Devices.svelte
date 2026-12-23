<script lang="ts">
  import { Alert, Button, Icon } from "@figlock/ui";

  import AddDeviceDialog from "./AddDeviceDialog.svelte";
  import { listDevices, revokeDevice, type Device } from "./devices";
  import RevokeDialog from "./RevokeDialog.svelte";
  import { errorOf, lock, vaultState } from "./vault";
  import { failure, getWorkspace } from "./workspace";

  const w = getWorkspace();

  let devices = $state<Device[] | null>(null);
  let error = $state("");
  let done = $state("");
  let revoking = $state<Device | null>(null);
  let keyKept = $state(false);
  let touchOn = $state(false);
  /** The session holds the key and the device does not keep one, so nothing prompts (ADR-0030). */
  let keyHeld = $state(false);
  let adding = $state(false);
  /** The vault removed this Mac: it cannot add a device, and sync is not there to ask for. */
  const removed = $derived(w.sync.view?.removed === true);

  /** "This Mac" has no date worth showing; the others say when the vault recorded them. */
  function addedOn(d: Device): string {
    if (d.thisDevice) return "This Mac";
    if (d.addedMs == null) return "Added to this vault";
    return `Added ${new Date(d.addedMs).toLocaleDateString(undefined, {
      year: "numeric",
      month: "short",
      day: "numeric",
    })}`;
  }

  async function load() {
    try {
      devices = await listDevices();
    } catch (e) {
      error = failure(w, e);
    }
  }

  // Loads on mount, and again after each sync, which can bring in a device paired elsewhere.
  $effect(() => {
    void w.sync.view?.lastSyncSecsAgo;
    void load();
  });

  /** Asks whether the Secret Key is on hand first, so the dialog only asks for it when it must. */
  async function readKey() {
    try {
      const s = await vaultState();
      // Kept by this Mac (Touch ID releases it) or held by this session (ADR-0030): no typed key either way.
      keyKept = s.secretKeyKept || s.secretKeyHeld;
      keyHeld = s.secretKeyHeld;
      touchOn = s.quickUnlock;
    } catch {
      keyKept = false;
      keyHeld = false;
      touchOn = false;
    }
  }

  async function startRevoke(d: Device) {
    done = "";
    await readKey();
    revoking = d;
  }

  async function startAdd() {
    done = "";
    await readKey();
    adding = true;
  }

  async function added(list: Device[], name: string) {
    adding = false;
    devices = list;
    error = "";
    done = `${name} is added. On ${name}, enter your password to finish.`;
  }

  async function addFailed(code: string, message: string) {
    adding = false;
    if (code === "locked") w.relock();
    else if (code === "needs_unlock") {
      await lock();
      w.relock(message);
    } else error = message;
  }

  async function revoke(password: string, secretKey: string, newPassword: string | null) {
    if (!revoking) return;
    const target = revoking;
    try {
      devices = await revokeDevice(target.id, password, secretKey, newPassword);
    } catch (e) {
      // A locked vault goes back to the unlock screen; anything else is shown in the dialog.
      const err = errorOf(e);
      if (err.code === "locked" || err.code === "revoke_uncertain" || err.code === "needs_unlock") {
        revoking = null;
        if (err.code === "needs_unlock") await lock();
        if (err.code === "locked") w.relock();
        else w.relock(err.message);
      }
      throw e;
    }
    revoking = null;
    error = "";
    done = newPassword
      ? `${target.name ?? "The device"} is revoked and the password is changed. Your other devices will ask for a full unlock with the new password.`
      : `${target.name ?? "The device"} is revoked.`;
  }
</script>

<section aria-labelledby="devices-title" class="grid gap-4">
  <h3 id="devices-title" class="sr-only">Devices</h3>

  <div
    class="grid justify-items-center gap-3 rounded-(--radius-lg) border border-border bg-surface px-6 py-6 text-center"
  >
    <span
      class="flex size-20 items-center justify-center rounded-full bg-primary-subtle text-primary"
      aria-hidden="true"
    >
      <Icon name="laptop" size={36} />
    </span>
    <p class="max-w-prose text-text-secondary">
      You can add other devices to your vault. Each one is approved here and keeps the vault
      encrypted.
    </p>
    <div class="w-full max-w-72">
      <Button block variant="primary" disabled={removed} onclick={() => void startAdd()}
        >Add device</Button
      >
    </div>
    {#if removed}
      <p class="text-sm text-text-secondary" data-testid="devices-add-removed">
        This Mac was removed from the vault, so it cannot add devices.
      </p>
    {/if}
  </div>

  {#if error}<Alert>{error}</Alert>{/if}
  {#if done}<Alert tone="info">{done}</Alert>{/if}

  {#if devices === null}
    {#if !error}<p class="text-text-secondary">Checking...</p>{/if}
  {:else}
    <div class="grid gap-2">
      <h4 class="font-semibold">Your devices</h4>
      <ul class="grid gap-2" aria-label="Devices">
        {#each devices.filter((d) => !d.revoked) as d (d.id)}
          <li
            class="flex items-center gap-3 rounded-(--radius-md) border border-border bg-surface p-3"
          >
            <span
              class="flex size-8 shrink-0 items-center justify-center rounded-(--radius-sm) bg-primary-subtle text-primary"
              aria-hidden="true"
            >
              <Icon name="laptop" />
            </span>
            <div class="min-w-0 flex-1">
              <p class="truncate font-medium">
                {d.name ?? "Unnamed device"}
              </p>
              <p class="text-(length:--text-xs) text-text-secondary">{addedOn(d)}</p>
            </div>
            {#if !d.thisDevice}
              <button
                type="button"
                class="inline-flex h-(--control-height-md) items-center justify-center rounded-(--radius-sm) border border-border px-4 text-(length:--text-sm) font-medium text-danger transition-colors duration-(--duration-fast) hover:bg-danger-subtle"
                onclick={() => void startRevoke(d)}
                aria-label="Revoke {d.name ?? 'device'}"
              >
                Revoke
              </button>
            {/if}
          </li>
        {/each}
      </ul>
    </div>
  {/if}

  <p class="flex items-center justify-center gap-2 text-(length:--text-sm) text-text-secondary">
    <Icon name="lock" size={14} />
    Your vault is end-to-end encrypted on all of your devices.
  </p>
</section>

{#if adding}
  <AddDeviceDialog
    {keyKept}
    {keyHeld}
    {touchOn}
    onerror={addFailed}
    onadded={added}
    onclose={() => (adding = false)}
  />
{/if}

{#if revoking}
  <RevokeDialog device={revoking} {keyKept} onrevoke={revoke} oncancel={() => (revoking = null)} />
{/if}
