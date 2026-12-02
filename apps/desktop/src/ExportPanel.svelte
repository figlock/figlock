<script lang="ts">
  import { Alert, Button, Icon, SecretKeyField, TextField } from "@figlock/ui";
  import { onMount } from "svelte";

  import { kindInfo, listDeleted, listItems, type ItemSummary } from "./items";
  import { errorOf, exportVault, vaultState, type VaultState } from "./vault";
  import { failure, getWorkspace } from "./workspace";

  const w = getWorkspace();

  let info = $state<Pick<VaultState, "secretKeyKept" | "secretKeyHeld" | "quickUnlock"> | null>(
    null,
  );
  /** The step: choose the items, then the options. `everything` skips the choice. */
  let step = $state<"choose" | "options">("choose");
  let everything = $state(false);
  let selected = $state<string[]>([]);
  let search = $state("");
  let hits = $state<ItemSummary[]>([]);
  let loaded = $state(false);
  const chosen = $derived(new Set(selected));
  const count = $derived(everything ? w.library.all.length : selected.length);
  let includeSecrets = $state(false);
  let includeDeleted = $state(false);
  let busy = $state(false);
  let error = $state("");
  let saved = $state(false);
  /** Asking for the password (and the Secret Key when this Mac has none) before secrets are exported. */
  let asking = $state(false);
  let password = $state("");
  let secretKey = $state("");
  let askKey = $state(false);
  let fieldError = $state<{ password?: string; key?: string }>({});
  let dialog = $state<HTMLDialogElement>();

  $effect(() => {
    if (asking) dialog?.showModal();
  });

  function close() {
    asking = false;
    password = "";
    secretKey = "";
    fieldError = {};
    dialog?.close();
  }

  /** Export with what is typed, or with none: the backend then asks for Touch ID where this Mac can. */
  async function run(typed?: { password: string; key: string }) {
    error = "";
    saved = false;
    busy = true;
    try {
      // The file holds exactly the chosen items, and with the toggle on every deleted one too.
      const ids = everything
        ? undefined
        : includeDeleted
          ? [...selected, ...(await listDeleted()).map((i) => i.id)]
          : selected;
      saved = await exportVault(
        includeSecrets,
        includeDeleted,
        ids,
        typed?.password,
        typed?.key || undefined,
      );
      if (typed) close();
    } catch (e) {
      const err = errorOf(e);
      if (err.code === "needs_password" || err.code === "needs_secret_key") {
        askKey = err.code === "needs_secret_key" || !(info?.secretKeyKept || info?.secretKeyHeld);
        asking = true;
        if (typed) error = err.message;
      } else if (err.code === "bad_secret_key") fieldError = { key: err.message };
      else if (asking) error = err.message;
      else error = failure(w, e);
    } finally {
      busy = false;
    }
  }

  function submit(e: Event) {
    e.preventDefault();
    fieldError = {};
    error = "";
    if (!password) fieldError.password = "Enter your password.";
    if (askKey && !secretKey) fieldError.key = "Enter your Secret Key.";
    if (fieldError.password || fieldError.key) return;
    void run({ password, key: secretKey });
  }

  let seq = 0;
  /** The list for the search box: the app core's search over titles, tags, domains and usernames. */
  async function find() {
    const mine = ++seq;
    const rows = await listItems(search.trim());
    if (mine === seq) hits = rows;
    loaded = true;
  }
  const toggle = (id: string) => {
    selected = chosen.has(id) ? selected.filter((x) => x !== id) : [...selected, id];
  };
  const selectAll = () => (selected = [...new Set([...selected, ...hits.map((i) => i.id)])]);
  /** Every item the search shows is chosen: the one toggle button then reads Deselect All. */
  const allShown = $derived(hits.length > 0 && hits.every((i) => chosen.has(i.id)));
  const toggleAll = () => (allShown ? deselectAll() : selectAll());
  const deselectAll = () => {
    const shown = new Set(hits.map((i) => i.id));
    selected = selected.filter((id) => !shown.has(id));
  };
  const startOptions = (all: boolean) => {
    everything = all;
    step = "options";
    saved = false;
    error = "";
  };
  const letter = (t: string) => (/^[a-z]/i.test(t.trim()) ? t.trim()[0].toUpperCase() : "#");
  /** Titles in order, in sections by first letter. */
  const groups = $derived.by(() => {
    const sorted = [...hits].sort((a, b) =>
      a.title.localeCompare(b.title, undefined, { sensitivity: "base" }),
    );
    const out: { letter: string; rows: ItemSummary[] }[] = [];
    for (const row of sorted) {
      const l = letter(row.title);
      const last = out[out.length - 1];
      if (last?.letter === l) last.rows.push(row);
      else out.push({ letter: l, rows: [row] });
    }
    return out;
  });

  onMount(async () => {
    void find();
    try {
      info = await vaultState();
    } catch (e) {
      error = failure(w, e);
    }
  });
</script>

{#if step === "choose"}
  <section aria-label="Choose items to export" class="grid gap-3">
    <div class="flex items-start gap-3 rounded-(--radius-md) border border-border bg-surface p-3">
      <Icon name="download" class="mt-0.5 text-text-tertiary" />
      <p class="text-text-secondary">Choose what goes in the file. Nothing is selected yet.</p>
    </div>
    <div class="relative">
      <Icon
        name="search"
        class="pointer-events-none absolute top-1/2 left-3 -translate-y-1/2 text-text-tertiary"
      />
      <input
        bind:value={search}
        oninput={find}
        type="search"
        placeholder="Search"
        aria-label="Search items to export"
        autocomplete="off"
        spellcheck="false"
        class="h-9 w-full rounded-(--radius-sm) border border-border-strong bg-surface pr-3 pl-9 text-text placeholder:text-text-tertiary"
      />
    </div>
    <p
      class="text-(length:--text-sm) text-text-secondary"
      aria-live="polite"
      data-testid="export-count"
    >
      {selected.length === 1 ? "1 item selected" : `${selected.length} items selected`}
    </p>
    {#if loaded && hits.length === 0}
      <p class="py-6 text-center text-text-secondary">
        {search.trim() ? `No items match "${search.trim()}"` : "There are no items to export."}
      </p>
    {:else}
      <div
        role="group"
        aria-label="Items"
        class="max-h-[50vh] overflow-auto rounded-(--radius-md) border border-border bg-surface"
      >
        {#each groups as g (g.letter)}
          <h3
            class="sticky top-0 bg-surface-sunken px-4 py-1 text-(length:--text-xs) leading-4 font-medium text-text-tertiary"
          >
            {g.letter}
          </h3>
          <ul class="divide-y divide-border">
            {#each g.rows as item (item.id)}
              {@const info = kindInfo(item.kind)}
              <li style="content-visibility: auto; contain-intrinsic-size: auto 56px">
                <label
                  class="grid min-h-14 cursor-pointer grid-cols-[1.25rem_2rem_minmax(0,1fr)] items-center gap-3 px-4 py-2 hover:bg-surface-sunken"
                >
                  <input
                    type="checkbox"
                    checked={chosen.has(item.id)}
                    onchange={() => toggle(item.id)}
                    aria-label="{item.title}, {item.subtitle || info.label}"
                    class="size-4 accent-primary"
                  />
                  <span
                    class="grid size-8 place-items-center rounded-full bg-surface-sunken font-semibold text-text-secondary"
                    aria-hidden="true"
                  >
                    {letter(item.title)}
                  </span>
                  <span class="grid min-w-0">
                    <span class="truncate font-semibold">{item.title}</span>
                    <span class="truncate text-(length:--text-sm) text-text-secondary">
                      {item.subtitle || info.label}
                    </span>
                  </span>
                </label>
              </li>
            {/each}
          </ul>
        {/each}
      </div>
    {/if}
    <div class="flex flex-wrap items-center gap-2">
      <Button onclick={toggleAll} disabled={hits.length === 0}>
        {allShown ? "Deselect All" : "Select All"}
      </Button>
      <span class="flex-1"></span>
      <Button onclick={() => startOptions(true)}>Export everything</Button>
      <Button
        variant="primary"
        onclick={() => startOptions(false)}
        disabled={selected.length === 0}
      >
        Continue
      </Button>
    </div>
  </section>
{:else}
  <section aria-label="Export" class="grid gap-3">
    <div class="flex items-start gap-3 rounded-(--radius-md) border border-border bg-surface p-3">
      <Icon name="download" class="mt-0.5 text-text-tertiary" />
      <p class="text-text-secondary">
        Save {everything
          ? "every item"
          : count === 1
            ? "the 1 item you chose"
            : `the ${count} items you chose`} as a JSON file you can keep or move to another program.
        The file is readable by anyone who gets it.
      </p>
    </div>
    <div>
      <Button onclick={() => (step = "choose")}>Change items</Button>
    </div>

    <label class="flex items-center gap-3 py-1">
      <input type="checkbox" bind:checked={includeDeleted} class="size-4 accent-primary" />
      <span
        >{everything
          ? "Include recently deleted items"
          : "Also include all recently deleted items"}</span
      >
    </label>
    <label class="flex items-start gap-3 py-1">
      <input
        type="checkbox"
        bind:checked={includeSecrets}
        class="mt-1 size-4 accent-primary"
        data-testid="include-secrets"
      />
      <span>
        Include passwords and other secrets
        <span class="block text-(length:--text-sm) text-text-secondary">
          They are written in plain text. {info?.quickUnlock
            ? "You confirm with Touch ID or your device password first."
            : "You type your password first."}
        </span>
      </span>
    </label>

    {#if includeSecrets}
      <Alert
        >This file will contain every secret in plain text. Keep it somewhere safe and delete it
        when you are done.</Alert
      >
    {/if}

    <div>
      <Button variant="primary" onclick={() => run()} disabled={busy}>
        {busy ? "Waiting..." : "Export..."}
      </Button>
    </div>
    <p class="text-(length:--text-xs) leading-4 text-text-tertiary" aria-live="polite">
      {#if saved}<span data-testid="export-saved">Saved.</span>{/if}
    </p>

    {#if error && !asking}<Alert>{error}</Alert>{/if}
  </section>
{/if}

{#if asking}
  <dialog
    bind:this={dialog}
    aria-labelledby="export-title"
    oncancel={(e) => {
      e.preventDefault();
      if (!busy) close();
    }}
    class="m-auto w-[calc(100vw-2rem)] max-w-120 rounded-(--radius-lg) border border-border bg-surface-raised p-0 text-text shadow-xl"
  >
    <form class="flex flex-col gap-4 p-6" onsubmit={submit}>
      <div class="flex flex-col gap-2">
        <h2 id="export-title" class="text-(length:--text-md) leading-6 font-semibold">
          Export with secrets
        </h2>
        <p class="text-text-secondary">
          Type your password to save the file with every secret in it.
        </p>
      </div>
      {#if error}<Alert>{error}</Alert>{/if}
      <TextField
        label="Password"
        type="password"
        bind:value={password}
        error={fieldError.password}
        disabled={busy}
        focus
      />
      {#if askKey}
        <SecretKeyField bind:value={secretKey} error={fieldError.key} disabled={busy} />
      {/if}
      <div class="grid grid-cols-2 gap-2">
        <Button onclick={close} disabled={busy}>Cancel</Button>
        <Button variant="primary" type="submit" disabled={busy}>
          {busy ? "Exporting..." : "Export"}
        </Button>
      </div>
    </form>
  </dialog>
{/if}
