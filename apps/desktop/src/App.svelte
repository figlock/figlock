<script lang="ts">
  import { onMount } from "svelte";

  import CantUnlock from "./CantUnlock.svelte";
  import Create from "./Create.svelte";
  import FinishSetup from "./FinishSetup.svelte";
  import Forgot from "./Forgot.svelte";
  import NewKitDialog from "./NewKitDialog.svelte";
  import MissingFolder from "./MissingFolder.svelte";
  import OpenExisting from "./OpenExisting.svelte";
  import RemovedDevice from "./RemovedDevice.svelte";
  import Unlock from "./Unlock.svelte";
  import { onSynced } from "./sync";
  import { updates } from "./updates.svelte";
  import Welcome from "./Welcome.svelte";
  import Workspace from "./Workspace.svelte";
  import {
    activity,
    forgetSetupKey,
    lock,
    onAutoLock,
    vaultState,
    type Storage,
    type VaultState,
  } from "./vault";

  let vault = $state<VaultState | null>(null);
  let failed = $state(false);
  let notice = $state("");
  let view = $state<"welcome" | "create" | "open" | "forgot">("welcome");
  /** Where "Open an existing vault" begins: its choice, pairing, or a folder on this Mac. */
  let openStart = $state<"choose" | "pair" | "folder">("choose");
  /** The place "Forgot your password?" was asked from, on the open screen. */
  let forgotFrom = $state<Storage | null>(null);
  /** This Mac was just set up: offer Touch ID and AutoFill once, inside the vault (FIG-434). */
  let fresh = $state(false);
  // Decided on the way in; turning both on inside the prompt keeps it open until Done.
  const offerSetup = $derived(
    fresh && vault?.phase === "unlocked" && !vault.pendingKit && vault.removedAtMs === null,
  );
  /** The person chose to keep reading the copy of a vault that removed this Mac (FIG-135). */
  let reading = $state(false);
  /** The locked Mac's way back in: `help` lists the cases, `recovery` is the Recovery Key flow (FIG-139). */
  let locked = $state<"" | "help" | "recovery">("");

  const refresh = () =>
    vaultState().then(
      (s) => (vault = s),
      () => (failed = true),
    );
  const enter = (s: VaultState) => {
    vault = s;
    notice = "";
    view = "welcome";
    reading = false;
    locked = "";
    fresh = false;
  };
  /** Into the vault from onboarding. */
  const enterNew = (s: VaultState) => {
    enter(s);
    openStart = "choose";
    forgotFrom = null;
    fresh = s.touchAvailable && (!s.quickUnlock || !s.autofill?.on);
    if (!fresh) void forgetSetupKey().catch(() => {});
  };
  const openAt = (start: "choose" | "pair" | "folder") => {
    openStart = start;
    view = "open";
  };

  onMount(() => {
    refresh();
    // Once at launch, quietly: it only shows something when there is an update (FIG-112).
    void updates.check(true);
    // The idle timer runs in the app core; tell it about input, at most once a second.
    let last = 0;
    const seen = () => {
      const now = Date.now();
      if (vault?.phase === "unlocked" && now - last > 1000) {
        last = now;
        activity().catch(() => {});
      }
    };
    const events = ["keydown", "pointerdown", "pointermove", "wheel"] as const;
    for (const e of events) window.addEventListener(e, seen, { passive: true });
    const off = onAutoLock(refresh);
    // Another device may have removed this one while the window is open; the core learns it on the same
    // refresh that takes in other changes and says so here, so the window blocks writes at once (FIG-138).
    const offSynced = onSynced(() => {
      if (vault?.phase === "unlocked" && vault.removedAtMs === null) void refresh();
    }).catch(() => () => {});
    return () => {
      for (const e of events) window.removeEventListener(e, seen);
      off.then((f) => f());
      offSynced.then((f) => f());
    };
  });

  async function lockNow() {
    await lock();
    await refresh();
  }
</script>

{#if failed}
  <main class="grid min-h-screen place-items-center p-6">
    <p class="text-text-secondary">Can't reach the app core. Restart FigLock and try again.</p>
  </main>
{:else if vault === null}
  <main class="grid min-h-screen place-items-center p-6">
    <p class="text-text-secondary">Starting...</p>
  </main>
{:else if vault.phase === "unlocked" && typeof vault.removedAtMs === "number" && !reading}
  <RemovedDevice
    removedAtMs={vault.removedAtMs}
    onread={() => (reading = true)}
    onleft={() => {
      reading = false;
      void refresh();
    }}
    onjoin={() => {
      reading = false;
      openAt("pair");
      void refresh();
    }}
  />
{:else if vault.phase === "unlocked"}
  <Workspace
    removedAtMs={vault.removedAtMs ?? null}
    onremoved={() => (reading = false)}
    onlock={lockNow}
    onlocked={(message) => {
      notice = message ?? "";
      void refresh();
    }}
  />
  {#if offerSetup}
    <FinishSetup {vault} onstate={(s) => (vault = s)} ondone={() => (fresh = false)} />
  {/if}
  {#if vault.pendingKit}
    <NewKitDialog
      secretKey={vault.pendingKit}
      ondone={() => {
        if (vault) vault = { ...vault, pendingKit: null };
      }}
    />
  {/if}
{:else if vault.phase === "locked" && vault.folderMissing}
  <MissingFolder
    missing={vault.folderMissing}
    onchanged={refresh}
    oncreate={() => {
      view = "create";
      void refresh();
    }}
  />
{:else if vault.phase === "locked" && locked === "help"}
  <CantUnlock
    onrecovery={() => (locked = "recovery")}
    onback={() => (locked = "")}
    onremoved={() => {
      locked = "";
      void refresh();
    }}
  />
{:else if vault.phase === "locked" && locked === "recovery"}
  <Forgot
    here
    from={{}}
    touchAvailable={vault.touchAvailable}
    onback={() => (locked = "help")}
    ondone={(s) => {
      enter(s);
      void forgetSetupKey().catch(() => {});
    }}
  />
{:else if vault.phase === "locked"}
  <Unlock {vault} {notice} ondone={enter} onforgot={() => (locked = "help")} />
{:else if view === "create"}
  <Create
    onback={() => (view = "welcome")}
    ondone={enterNew}
    onopenfolder={() => openAt("folder")}
  />
{:else if view === "open"}
  <OpenExisting
    start={openStart}
    onback={() => {
      openStart = "choose";
      view = "welcome";
    }}
    ondone={enterNew}
    onforgot={(from) => {
      forgotFrom = from;
      view = "forgot";
    }}
  />
{:else if view === "forgot" && forgotFrom}
  <Forgot
    touchAvailable={vault.touchAvailable}
    from={forgotFrom}
    onback={() => openAt("choose")}
    ondone={enterNew}
  />
{:else}
  <Welcome onpick={(v) => (view = v)} />
{/if}
