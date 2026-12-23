// Stands in for the Tauri app core in a browser, so Playwright can drive the real Svelte UI (FIG-91).
// It keeps a small in-memory vault and answers the same commands the Rust side does. Test data only.
// Options come from `window.__FAKE__` (set by e2e/core.ts before this runs); the state is on `window.__core`
// so a test can inspect it, for example to prove a secret never reached the window.
(() => {
  const opts = window.__FAKE__ ?? {};
  const PASSWORD = "correct horse battery";
  const KEY = "FL1-ABCD-EFGH-JKMN-PQRS-TVWX-YZ23-4567-89AB";
  // The Secret Key another device made, for the stale-key scenarios.
  const NEW_KEY = "FL1-WXYZ-2345-6789-ABCD-EFGH-JKMN-PQRS-TVWX";
  const SECRET_SCALARS = ["password", "totp", "token", "private_key", "passphrase"];
  const isSecret = (k) =>
    SECRET_SCALARS.includes(k) || k.startsWith("env/") || /^custom\/[^/]+\/value$/.test(k);

  const core = (window.__core = {
    phase: opts.phase ?? "unlocked",
    items: new Map(),
    deleted: new Set(),
    seq: 0,
    calls: [],
    copied: [],
    sync: {
      enabled: false,
      state: "off",
      signedIn: false,
      signedInSecsAgo: null,
      signedInAs: null,
      canSignIn: true,
      lastSyncSecsAgo: null,
      message: null,
      fork: false,
      needsUnlock: false,
      localFolder: "/Users/test/FigLock",
      ...(opts.sync ?? {}),
    },
    health: opts.health ?? null,
    failNext: null,
    cli: { state: "not_installed", ...(opts.cli ?? {}) },
    // What the update feed answers: `update` is `{ version, notes }` when there is a newer version.
    update: opts.update ?? null,
    updateState: opts.updateUnavailable ? "unavailable" : "idle",
    // iCloud Drive (ADR-0043): whether this Mac has it and it is on, whether sync to it is on, and how it is going.
    icloud: {
      available: opts.icloud?.available ?? true,
      ready: opts.icloud?.ready ?? true,
      folderExists: opts.icloudOn ?? false,
      help:
        opts.icloud?.help ??
        'iCloud Drive is turned off or not signed in on this Mac. Open System Settings, click your name, choose iCloud, then Drive, and turn on "Sync this Mac". Then try again.',
    },
    icloudOn: opts.icloudOn ?? false,
    icloudState: opts.icloudState ?? "idle",
    icloudLast: opts.icloudOn ? (opts.icloudLast ?? 120) : null,
    icloudMessage: opts.icloudMessage ?? null,
    // The local vault folder is gone (FIG-118): `{ path, canRestore }`, or null when it is there.
    folderMissing: opts.folderMissing ?? null,
    // What the person picks in the folder dialog.
    pickedFolder: opts.pickedFolder ?? null,
    // What the Agents page shows (FIG-289), and the ends of approvals the person asked for.
    agents: {
      mode: opts.agents?.mode ?? "hosting",
      locked: false,
      grants: (opts.agents?.grants ?? []).map((g) => ({
        programPath: `/opt/agent/bin/${g.program}`,
        says: null,
        scope: "item",
        mode: "run",
        secondsLeft: null,
        ...g,
      })),
      audit: opts.agents?.audit ?? [],
      auditBrokenAt: opts.agents?.auditBrokenAt ?? null,
      revoked: [],
    },
    /** Folders the vault syncs to (Dropbox, Syncthing, a NAS), and the ones the fake refused, with no change made. */
    folders: [],
    refusedFolders: [],
    // The Google sign-in waits for the browser until Cancel; restore from Drive fails with this error.
    signInHangs: opts.signInHangs ?? false,
    restoreFails: opts.restoreFails ?? null,
    deleteEverywhereFails: opts.deleteEverywhereFails ?? null,
    autolockSecs: opts.autolockSecs ?? 300,
    // Another device rotated the Secret Key: the one this Mac keeps opens nothing (ADR-0034).
    secretKeyStale: opts.secretKeyStale ?? false,
    // The vault removed this Mac (FIG-135): when, in Unix milliseconds, or null.
    removedAtMs: opts.removedAtMs ?? null,
    // The person stopped keeping the Secret Key here: it is asked for at every unlock until kept again (FIG-142).
    keyOptedOut: opts.keyOptedOut ?? false,
    // This window holds the Secret Key it unlocked with (ADR-0030).
    keyHeld: opts.keyHeld ?? true,
    // Touch ID: whether this Mac has it, and whether it unlocks this vault (FIG-141).
    touchAvailable: opts.touchAvailable ?? false,
    autofillOn: false,
    quickUnlock: opts.quickUnlock ?? false,
    // This Mac keeps no Secret Key, so the Secret Key is made from what the person types (FIG-134).
    keyNotKept: opts.keyNotKept ?? false,
    // What the save dialog does: the kits written so far, and whether the person cancels the dialog.
    kitsSaved: [],
    kitDialogCancelled: opts.kitDialogCancelled ?? false,
    // Exports written so far (FIG-287), and whether Touch ID is declined when a secrets export asks.
    exports: [],
    // Import (FIG-285): what the chosen file gives, the sources asked for, and how many items were added.
    importFile: opts.importFile ?? {},
    importAsked: [],
    importHeld: false,
    importAdded: [],
    touchDeclined: opts.touchDeclined ?? false,
    // What deleting the Drive copy answers (FIG-122): the files deleted so far, and an error to give instead.
    driveDeletes: [],
    deleteFails: opts.deleteFails ?? null,
  });
  let cancelSignIn = null;

  // What the window sees of sync: one row per place, and one word for all of them.
  const ICLOUD_PATH = "/Users/test/Library/Mobile Documents/com~apple~CloudDocs/FigLock";
  const SEVERITY = [
    "sign_in",
    "lost",
    "foreign",
    "unavailable",
    "failed",
    "offline",
    "waiting",
    "syncing",
    "idle",
  ];
  const syncView = () => {
    const remotes = [];
    if (core.sync.enabled)
      remotes.push({
        id: "drive",
        kind: "drive",
        name: "Google Drive",
        path: null,
        state: core.sync.state,
        lastSyncSecsAgo: core.sync.lastSyncSecsAgo,
        message: core.sync.message,
      });
    if (core.icloudOn)
      remotes.push({
        id: `folder:${ICLOUD_PATH}`,
        kind: "icloud",
        name: "iCloud Drive",
        path: ICLOUD_PATH,
        state: core.icloudState,
        lastSyncSecsAgo: core.icloudLast,
        message: core.icloudMessage,
      });
    for (const f of core.folders)
      remotes.push({
        id: `folder:${f.path}`,
        kind: "folder",
        name: f.path.split("/").pop(),
        path: f.path,
        state: f.state ?? "idle",
        lastSyncSecsAgo: 0,
        message: null,
      });
    const worst = remotes
      .map((r) => r.state)
      .sort((a, b) => SEVERITY.indexOf(a) - SEVERITY.indexOf(b))[0];
    const attention = remotes.find((r) => r.state === worst);
    return {
      ...core.sync,
      enabled: remotes.length > 0,
      state: remotes.length ? worst : "off",
      message: attention?.message ?? null,
      lastSyncSecsAgo: remotes.length
        ? Math.min(...remotes.map((r) => r.lastSyncSecsAgo ?? Infinity))
        : null,
      remotes,
      icloud: { ...core.icloud, folderExists: core.icloud.folderExists || core.icloudOn },
    };
  };

  const now = Date.now();
  const seed = (kind, fields, secrets, ageDays = 1) => {
    const id = `item-${++core.seq}`;
    core.items.set(id, {
      id,
      kind,
      fields,
      secrets,
      files: [],
      updatedMs: now - ageDays * 86_400_000,
    });
    return id;
  };
  for (const s of opts.items ?? []) {
    const id = seed(s.kind, s.fields, s.secrets ?? {}, s.ageDays);
    if (s.deleted) core.deleted.add(id);
  }

  const RECOVERY = "FLR1-5EV5-92S1-ZY3E-13NH-6AWA-FE6K-ZBQ1-VK55-EA1P-MHKR-J3GY-ZTAF-1V86-DRWY";
  /** Into the vault from onboarding: a vault read from Drive or iCloud keeps syncing there. */
  const openWith = (storage) => {
    core.phase = "unlocked";
    if (storage?.drive)
      core.sync = { ...core.sync, enabled: true, state: "idle", lastSyncSecsAgo: 0 };
    if (storage?.icloud) {
      core.icloudOn = true;
      core.icloudLast = 0;
    }
  };

  const state = () => ({
    phase: core.phase,
    version: "9.9.9",
    quickUnlock: core.quickUnlock,
    touchAvailable: core.touchAvailable,
    secretKeyKept: !core.keyNotKept && !core.keyOptedOut,
    secretKeyStale: core.secretKeyStale,
    secretKeyProtection: core.keyNotKept || core.keyOptedOut ? null : "keychain",
    secretKeyOptedOut: core.keyOptedOut,
    secretKeyHeld: core.keyHeld,
    autofill: {
      available: core.quickUnlock,
      on: core.autofillOn && core.quickUnlock,
      published: core.autofillOn && core.quickUnlock,
    },
    autolockSecs: core.autolockSecs,
    recoveryEnabled: false,
    pendingKit: null,
    folderMissing: core.folderMissing,
    removedAtMs: core.removedAtMs,
  });

  const subtitle = (i) =>
    i.fields.username ?? i.fields.provider ?? (i.fields["url/a"] ? i.fields["url/a"] : "") ?? "";
  const summary = (i) => ({
    id: i.id,
    kind: i.kind,
    title: i.fields.title,
    subtitle: subtitle(i) || "",
    updatedMs: i.updatedMs,
  });
  const fail = (code, message) => Promise.reject({ code, message });
  const find = (id) =>
    core.items.get(id) ?? Promise.reject({ code: "not_found", message: "That item is gone." });

  // A tiny stand-in for the core's strength meter and generators. Not real randomness; the tests use the shape.
  const level = (bits) => (bits < 40 ? "weak" : bits < 75 ? "fair" : "strong");
  const bitsOf = (v) => {
    const pool =
      (/[a-z]/.test(v) ? 26 : 0) +
      (/[A-Z]/.test(v) ? 26 : 0) +
      (/[0-9]/.test(v) ? 10 : 0) +
      (/[^a-zA-Z0-9]/.test(v) ? 32 : 0);
    return Math.round(v.length * Math.log2(Math.max(pool, 2)));
  };
  const strength = (v) => ({ level: level(bitsOf(v)), bits: bitsOf(v) });
  const pick = (chars, n) =>
    Array.from({ length: n }, (_, i) => chars[(i * 7 + core.seq++) % chars.length]).join("");
  const WORDS = [
    "amber",
    "bridge",
    "cobalt",
    "delta",
    "ember",
    "falcon",
    "garnet",
    "harbor",
    "island",
    "juniper",
    "kettle",
    "lantern",
    "meadow",
    "nectar",
    "orchid",
    "pebble",
  ];

  const updateView = (state) => ({
    state,
    current: "9.9.9",
    version: state === "available" || state === "ready" ? core.update?.version : null,
    notes: state === "available" ? (core.update?.notes ?? null) : null,
  });

  const cliView = () => ({
    state: core.cli.state,
    link: "~/.local/bin/figlock",
    dir: "~/.local/bin",
    external: core.cli.state === "external" ? "/opt/homebrew/bin/figlock" : null,
  });

  const commands = {
    vault_state: () => state(),
    choose_folder: () => core.pickedFolder,
    locate_folder: ({ folder }) => {
      if (folder.includes("empty"))
        return fail("no_vault", "There is no FigLock vault in that folder.");
      core.folderMissing = null;
    },
    restore_from_drive: () => {
      if (core.restoreFails) {
        const failure = core.restoreFails;
        // The next try works once the person has signed in again.
        core.restoreFails = null;
        return fail(failure.code, failure.message);
      }
      core.folderMissing = null;
    },
    forget_vault: ({ confirmed }) => {
      if (!confirmed)
        return fail("not_confirmed", "Confirm that this Mac should stop using this vault.");
      core.folderMissing = null;
      core.phase = "none";
    },
    forget_locked_vault: ({ confirmed }) => {
      if (!confirmed)
        return fail("not_confirmed", "Confirm that this Mac should stop using this vault.");
      if (core.phase === "unlocked") return fail("failed", "Lock the vault first.");
      core.phase = "none";
    },
    unlock: ({ password, secretKey }) => {
      if (password !== PASSWORD)
        return fail(
          "wrong_password",
          "That password did not open the vault. Check it and try again.",
        );
      // An opted out Mac keeps no key, so it must be typed; typing it does not bring the keeping back.
      if (core.keyOptedOut && !secretKey)
        return fail("needs_secret_key", "This Mac does not have your Secret Key.");
      if (core.keyOptedOut && secretKey !== KEY)
        return fail("wrong_credentials", "That password and Secret Key do not match this vault.");
      if (core.secretKeyStale) {
        if (!secretKey) return fail("needs_secret_key", "This Mac does not have your Secret Key.");
        if (secretKey !== NEW_KEY)
          return fail("wrong_credentials", "That password and Secret Key do not match this vault.");
        core.secretKeyStale = false;
      }
      core.phase = "unlocked";
      return state();
    },
    forget_secret_key: () => {
      core.keyOptedOut = true;
      return state();
    },
    keep_secret_key: ({ password, secretKey }) => {
      if (!secretKey && !core.keyHeld)
        return fail(
          "needs_secret_key",
          "Type your Secret Key from your downloaded copy to continue.",
        );
      if (secretKey && (password !== PASSWORD || secretKey !== KEY))
        return fail("wrong_credentials", "That password and Secret Key do not match this vault.");
      core.keyOptedOut = false;
      return state();
    },
    quick_unlock: () => {
      if (!core.quickUnlock)
        return fail("quick_unavailable", "Touch ID is off. Type your password.");
      core.phase = "unlocked";
      return state();
    },
    turn_touch_id_off: () => {
      core.quickUnlock = false;
      core.autofillOn = false;
      return state();
    },
    turn_autofill_on: () => {
      if (!core.quickUnlock)
        return fail("autofill_unavailable", "AutoFill needs Touch ID turned on for FigLock.");
      core.autofillOn = true;
      return state();
    },
    turn_autofill_off: () => {
      core.autofillOn = false;
      return state();
    },
    open_autofill_settings: () => null,
    turn_touch_id_on: ({ password, secretKey }) => {
      if (core.keyNotKept && !secretKey)
        return fail(
          "needs_secret_key",
          "Type your Secret Key from your downloaded copy to continue.",
        );
      if (password !== PASSWORD || (core.keyNotKept && secretKey !== KEY))
        return fail("wrong_credentials", "That password and Secret Key do not match this vault.");
      core.quickUnlock = true;
      return state();
    },
    update_secret_key: ({ password, secretKey }) => {
      if (password !== PASSWORD || secretKey !== NEW_KEY)
        return fail("wrong_credentials", "That password and Secret Key do not match this vault.");
      core.secretKeyStale = false;
      return state();
    },
    lock: () => {
      core.phase = "locked";
    },
    set_autolock: ({ secs }) => {
      if (![60, 120, 300, 600, 900, 1800, 3600].includes(secs))
        return fail("failed", "Choose one of the times FigLock offers.");
      core.autolockSecs = secs;
      return state();
    },
    activity: () => {},
    list_items: ({ query }) => {
      const q = (query ?? "").trim().toLowerCase();
      return [...core.items.values()]
        .filter((i) => !core.deleted.has(i.id))
        .filter((i) => !q || `${i.fields.title} ${subtitle(i)}`.toLowerCase().includes(q))
        .sort((a, b) => a.fields.title.localeCompare(b.fields.title))
        .map(summary);
    },
    list_deleted: () => [...core.items.values()].filter((i) => core.deleted.has(i.id)).map(summary),
    item_detail: ({ id }) => {
      const i = find(id);
      if (i instanceof Promise) return i;
      return {
        id,
        kind: i.kind,
        deleted: core.deleted.has(id),
        updatedMs: i.updatedMs,
        fields: i.fields,
        secrets: Object.keys(i.secrets),
        files: i.files,
      };
    },
    item_for_edit: ({ id }) => {
      const i = find(id);
      if (i instanceof Promise) return i;
      return {
        id,
        kind: i.kind,
        fields: i.fields,
        secrets: Object.keys(i.secrets),
        files: i.files,
      };
    },
    reveal_field: ({ id, field }) =>
      find(id).secrets?.[field] ?? fail("not_found", "No such field."),
    copy_field: ({ id, field }) => {
      core.copied.push(`${id}:${field}`);
      return 30;
    },
    copy_text: ({ value }) => {
      core.copied.push(`text:${value.length}`);
      return 30;
    },
    add_item: ({ kind, draft }) => {
      const fields = {};
      const secrets = {};
      for (const [k, v] of Object.entries(draft.fields)) (isSecret(k) ? secrets : fields)[k] = v;
      const id = `item-${++core.seq}`;
      core.items.set(id, { id, kind, fields, secrets, files: [], updatedMs: Date.now() });
      return id;
    },
    update_item: ({ id, draft }) => {
      const i = find(id);
      if (i instanceof Promise) return i;
      for (const k of draft.clear) delete i.secrets[k];
      const next = {};
      for (const [k, v] of Object.entries(draft.fields)) {
        if (isSecret(k)) i.secrets[k] = v;
        else next[k] = v;
      }
      i.fields = next;
      i.updatedMs = Date.now();
    },
    delete_item: ({ id }) => {
      core.deleted.add(id);
    },
    restore_item: ({ id }) => {
      core.deleted.delete(id);
    },
    restore_all: () => {
      const n = core.deleted.size;
      core.deleted.clear();
      return n;
    },
    clear_staged: () => {},
    generate_password: ({ spec }) => {
      const sets = [
        spec.lower && "abcdefghijkmnopqrstuvwxyz",
        spec.upper && "ABCDEFGHJKLMNPQRSTUVWXYZ",
        spec.digits && "23456789",
        spec.symbols && "!@#$%^&*",
      ].filter(Boolean);
      const value = pick(sets.join("") || "a", spec.length);
      return { value, strength: strength(value) };
    },
    generate_passphrase: ({ spec }) => {
      const sep = { hyphen: "-", dot: ".", space: " ", none: "" }[spec.separator];
      const words = Array.from({ length: spec.words }, (_, i) => {
        const w = WORDS[(i * 5 + core.seq++) % WORDS.length];
        return spec.capitalize ? w[0].toUpperCase() + w.slice(1) : w;
      });
      const value = words.join(sep) + (spec.addNumber ? `${sep}7` : "");
      return { value, strength: { level: "strong", bits: spec.words * 12 } };
    },
    password_strength: ({ value }) => strength(value),
    health_report: ({ checkBreaches }) => {
      if (core.health)
        return { ...core.health, breachChecked: checkBreaches && !core.health.breachFailed };
      const rows = [];
      for (const i of core.items.values()) {
        if (core.deleted.has(i.id) || !i.secrets.password) continue;
        const bits = bitsOf(i.secrets.password);
        if (bits < 40)
          rows.push({ id: i.id, weakBits: bits, reusedWith: 0, oldDays: null, breached: null });
      }
      return { checked: core.items.size, rows, breachChecked: checkBreaches, breachFailed: false };
    },
    // ---- onboarding (FIG-434) ----
    default_folder: () => ({
      path: "/Users/test/Library/Application Support/FigLock/vault",
      hasVault: opts.vaultAtDefault ?? false,
    }),
    find_vault: ({ storage }) => {
      core.lastFind = storage;
      if (storage.icloud && opts.icloudNotArrived)
        return fail("failed", "The vault has not arrived from iCloud Drive yet.");
      return !(opts.noVault ?? false);
    },
    create_vault: ({ storage }) => {
      core.lastCreate = storage;
      return { secretKey: KEY };
    },
    cancel_create: () => {
      core.lastCreate = null;
    },
    copy_new_secret_key: () => {
      core.copied.push("secret-key");
      return 30;
    },
    save_emergency_kit: () => true,
    check_kit_key: ({ typed }) => typed.trim().toUpperCase() === KEY.split("-").slice(-2).join("-"),
    recovery_prepare: () => ({ code: RECOVERY }),
    save_recovery_kit: () => true,
    recovery_check: ({ answer }) =>
      answer.trim().toUpperCase() === RECOVERY.split("-").slice(-2).join("-"),
    recovery_use_draft: () => {
      core.recoveryMade = true;
    },
    recovery_skip: () => {
      core.recoveryMade = false;
    },
    recovery_cancel: () => {},
    finish_create: ({ touchId }) => {
      core.lastTouchId = touchId;
      core.phase = "unlocked";
      return state();
    },
    open_existing: ({ storage, password, secretKey, touchId }) => {
      if (password !== PASSWORD || secretKey !== KEY)
        return fail("wrong_credentials", "That password and Secret Key do not match this vault.");
      core.lastOpen = storage;
      core.lastTouchId = touchId;
      openWith(storage);
      return state();
    },
    join_start: ({ storage, code }) => {
      if (code.replace(/-/g, "").length !== 20)
        return fail("invite", "That code is not complete. It has 20 letters and numbers.");
      core.joining = storage;
      return "K7M 2QX";
    },
    join_answered: () => true,
    join_cancel: () => {
      core.joining = null;
    },
    join_finish: ({ password, touchId }) => {
      if (password !== PASSWORD)
        return fail("wrong_credentials", "That password is not right. Try again.");
      core.lastTouchId = touchId;
      openWith(core.joining);
      return state();
    },
    turn_touch_id_on_after_setup: () => {
      core.quickUnlock = true;
      return state();
    },
    forget_setup_key: () => {},
    drive_sign_out: () => {
      core.sync = { ...core.sync, signedIn: false };
      return { revoked: true };
    },
    sync_status: () => syncView(),
    icloud_status: () => ({ ...core.icloud }),
    update_check: () => {
      if (core.updateState === "unavailable") return updateView("unavailable");
      if (core.failUpdateCheck) return fail("update_check_failed", core.failUpdateCheck);
      if (!core.update) return updateView("up_to_date");
      core.updateState = "available";
      return updateView("available");
    },
    update_install: () => {
      core.updateState = "ready";
      return updateView("ready");
    },
    restart_app: () => {
      core.restarted = true;
    },
    cli_tool_status: () => cliView(),
    install_cli_tool: () => {
      core.cli.state = "installed";
      return cliView();
    },
    remove_cli_tool: () => {
      core.cli.state = "not_installed";
      return cliView();
    },
    sync_now: ({ remote }) => {
      // A place syncs when asked, or when no place was named; one that is not available stays so.
      if (core.sync.enabled && (!remote || remote === "drive"))
        core.sync = { ...core.sync, state: "idle", lastSyncSecsAgo: 0, message: null };
      if (core.icloudOn && (!remote || remote.startsWith("folder:")) && core.icloud.ready) {
        core.icloudState = "idle";
        core.icloudLast = 0;
        core.icloudMessage = null;
      }
      return syncView();
    },
    sync_enable_icloud: () => {
      if (!core.icloud.ready) return fail("failed", core.icloud.help);
      core.icloudOn = true;
      core.icloudState = "idle";
      core.icloudLast = 0;
      core.icloudMessage = null;
      return syncView();
    },
    agents: () => ({
      mode: core.agents.mode,
      locked: core.agents.locked,
      grants: core.agents.grants.map((g) => ({
        ...g,
        how:
          g.mode === "http"
            ? "http: figlock makes the request and adds the secret; the program never sees it"
            : g.mode === "reveal"
              ? "reveal: the program is given the secret value itself"
              : "run: the secret is put in the environment of a program figlock starts",
        duration: g.secondsLeft === null ? "until the broker is locked" : "15 minutes",
      })),
    }),
    agent_revoke: ({ id }) => {
      const had = core.agents.grants.some((g) => g.id === id);
      core.agents.grants = core.agents.grants.filter((g) => g.id !== id);
      core.agents.revoked.push(id);
      if (had)
        core.agents.audit = [
          { event: "grant.revoked", what: "revoked by you" },
          ...core.agents.audit,
        ];
      return had;
    },
    agent_lock_broker: () => {
      core.agents.grants = [];
      core.agents.locked = true;
    },
    agent_audit: () => {
      const all = core.agents.audit.map((r, i, a) => ({
        seq: a.length - i,
        atMs: Date.UTC(2026, 10, 29, 12, 0, 0) - i * 60_000,
        program: null,
        programPath: null,
        what: null,
        item: null,
        host: null,
        field: null,
        mode: null,
        reason: null,
        code: null,
        ...r,
      }));
      const at = core.agents.auditBrokenAt;
      const rows = at === null ? all : all.filter((r) => r.seq < at);
      return { verified: at === null, brokenAt: at, damagedTail: false, total: rows.length, rows };
    },
    sync_add_folder: ({ path }) => {
      const refuse = (message) => {
        core.refusedFolders.push(path);
        return fail("failed", message);
      };
      if (path === core.sync.localFolder || path.startsWith(`${core.sync.localFolder}/`))
        return refuse(
          `${path} and the vault folder ${core.sync.localFolder} contain one another, so it cannot be a sync folder`,
        );
      if (path.includes("photos"))
        return refuse(
          `${path} already holds other files, so FigLock will not put a vault in it. Pick an empty folder, or the folder that already holds this vault. Nothing was changed`,
        );
      if (!core.folders.some((f) => f.path === path)) core.folders.push({ path });
      return syncView();
    },
    sync_disable_remote: ({ remote }) => {
      if (remote.startsWith("folder:") && !remote.includes("com~apple~CloudDocs"))
        core.folders = core.folders.filter((f) => `folder:${f.path}` !== remote);
      else if (remote === "drive")
        core.sync = { ...core.sync, enabled: false, state: "off", lastSyncSecsAgo: null };
      else core.icloudOn = false;
      return syncView();
    },
    restore_from_icloud: () => {
      core.folderMissing = null;
    },
    sync_enable: () => {
      if (!core.sync.signedIn) return fail("drive_sign_in", "Sign in to Google first.");
      core.sync = {
        ...core.sync,
        enabled: true,
        state: "idle",
        lastSyncSecsAgo: 0,
      };
      return syncView();
    },
    sync_disable: () => {
      core.sync = { ...core.sync, enabled: false, state: "off", lastSyncSecsAgo: null };
      return syncView();
    },
    sync_delete_remote: ({ confirmation }) => {
      if (confirmation.trim().toLowerCase() !== "delete from google drive")
        return fail("not_confirmed", "Type the phrase exactly. Nothing was deleted.");
      if (core.deleteFails) return fail(core.deleteFails.code, core.deleteFails.message);
      core.driveDeletes.push(confirmation);
      core.sync = {
        ...core.sync,
        enabled: false,
        state: "off",
        lastSyncSecsAgo: null,
      };
      return syncView();
    },
    save_emergency_kit_again: ({ password, secretKey }) => {
      if (core.keyNotKept || core.keyOptedOut) {
        if (!password || !secretKey)
          return fail("no_secret_key", "This Mac is not keeping your Secret Key.");
        if (password !== PASSWORD || secretKey !== KEY)
          return fail("wrong_credentials", "That password and Secret Key do not match this vault.");
      }
      if (core.kitDialogCancelled) return false;
      core.kitsSaved.push(secretKey ?? KEY);
      return true;
    },
    export_vault: ({ includeSecrets, includeDeleted, itemIds, password, secretKey }) => {
      if (includeSecrets) {
        if (password) {
          if (core.keyNotKept && !secretKey)
            return fail(
              "needs_secret_key",
              "Type your Secret Key from your downloaded copy to continue.",
            );
          if (password !== PASSWORD || (core.keyNotKept && secretKey !== KEY))
            return fail(
              "wrong_credentials",
              "That password and Secret Key do not match this vault.",
            );
        } else if (!core.quickUnlock || core.keyNotKept) {
          return fail("needs_password", "Type your password to export with secrets.");
        } else if (core.touchDeclined) {
          return fail("not_confirmed", "Nothing was exported because Touch ID was not confirmed.");
        }
      }
      core.exports.push({
        includeSecrets,
        includeDeleted,
        itemIds: itemIds ?? null,
        password: password ?? null,
      });
      return !core.kitDialogCancelled;
    },
    import_choose: ({ source }) => {
      const f = core.importFile;
      core.importAsked.push(source);
      if (f.cancelled) return null;
      if (f.error) return fail(f.error.code, f.error.message);
      core.importHeld = true;
      return f.preview;
    },
    import_commit: () => {
      if (!core.importHeld) return fail("nothing_to_import", "Choose a file to import first.");
      core.importHeld = false;
      const n = core.importFile.preview.logins + core.importFile.preview.notes;
      core.importAdded.push(n);
      return n;
    },
    import_discard: () => {
      core.importHeld = false;
    },
    remove_vault_from_mac: ({ confirmed }) => {
      if (!confirmed)
        return fail("not_confirmed", "Confirm that this Mac should stop using this vault.");
      core.phase = "none";
    },
    delete_vault_everywhere: ({ confirmation }) => {
      if (confirmation.trim().toLowerCase() !== "delete vault everywhere")
        return fail("not_confirmed", "Type the phrase exactly. Nothing was deleted.");
      if (core.deleteEverywhereFails) return fail(...core.deleteEverywhereFails);
      core.phase = "none";
    },
    leave_vault: () => {
      if (core.removedAtMs === null) return fail("not_removed", "This Mac has not been removed.");
      core.removedAtMs = null;
      core.phase = "none";
    },
    sync_sign_out: () => {
      const revoked = !core.sync.signOutUnrevoked;
      core.sync = {
        ...core.sync,
        enabled: false,
        signedIn: false,
        signedInSecsAgo: null,
        signedInAs: null,
        state: "off",
        lastSyncSecsAgo: null,
      };
      return { revoked };
    },
    drive_sign_in: () => {
      if (core.signInHangs)
        return new Promise((_, reject) => {
          cancelSignIn = () =>
            reject({ code: "sign_in_cancelled", message: "Google sign-in was cancelled." });
        });
      core.sync = {
        ...core.sync,
        signedIn: true,
        signedInSecsAgo: 0,
        signedInAs: "mira@example.com",
      };
      return { canSignIn: true, signedIn: true };
    },
    drive_cancel_sign_in: () => {
      cancelSignIn?.();
      cancelSignIn = null;
    },
    // A sign-in made before the address was kept: Google tells it once, and offline says nothing.
    sync_refresh_account: () => {
      if (core.sync.signedIn && !core.sync.signedInAs && core.sync.learnableAs)
        core.sync = { ...core.sync, signedInAs: core.sync.learnableAs };
      return syncView();
    },
    drive_status: () => ({ canSignIn: true, signedIn: core.sync.signedIn }),
    devices: () => [
      {
        id: "dev-1",
        name: "This Mac",
        fingerprint: "AB12-CD34",
        addedMs: 1700000000000,
        thisDevice: true,
        revoked: false,
      },
    ],
    // The in-app page window: the fake only records which page was asked for.
    open_about_page: ({ pageId }) => {
      (core.aboutPages ??= []).push(pageId);
    },
    "plugin:event|listen": () => 1,
    "plugin:event|unlisten": () => {},
  };

  let callbacks = 0;
  window.__TAURI_INTERNALS__ = {
    metadata: {
      currentWindow: { label: "main" },
      currentWebview: { windowLabel: "main", label: "main" },
    },
    transformCallback: () => ++callbacks,
    unregisterCallback: () => {},
    convertFileSrc: (p) => p,
    invoke: async (cmd, args) => {
      core.calls.push(cmd);
      if (core.failNext && core.failNext.cmd === cmd) {
        const f = core.failNext;
        core.failNext = null;
        return fail(f.code, f.message);
      }
      const run = commands[cmd];
      if (!run) throw new Error(`the fake app core has no command ${cmd}`);
      return run(args ?? {});
    },
  };
  window.__TAURI_EVENT_PLUGIN_INTERNALS__ = { unregisterListener: () => {} };
})();
