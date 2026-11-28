<script lang="ts">
  import { Alert, Badge, Button, ConfirmDialog, Icon } from "@figlock/ui";
  import { onMount } from "svelte";

  import {
    agentAudit,
    agentLockBroker,
    agentRevoke,
    agentsView,
    EVENT_WORDS,
    type AgentsView,
    type AuditRow,
    type AuditView,
  } from "./agent";
  import { plural } from "./util";
  import { failure, getWorkspace } from "./workspace";

  const w = getWorkspace();

  let view = $state<AgentsView | null>(null);
  let audit = $state<AuditView | null>(null);
  let error = $state("");
  let locking = $state(false);
  let busy = $state(false);
  let filter = $state("");

  async function load() {
    try {
      view = await agentsView();
      audit = await agentAudit();
    } catch (e) {
      error = failure(w, e);
    }
  }

  // Time left counts down in the broker, so look again every few seconds while the page is open.
  onMount(() => {
    void load();
    const timer = setInterval(async () => {
      try {
        view = await agentsView();
      } catch {
        // The next look tries again; a locked vault is caught by the loads that follow a click.
      }
    }, 5000);
    return () => clearInterval(timer);
  });

  async function revoke(id: string) {
    busy = true;
    error = "";
    try {
      await agentRevoke(id);
      await load();
    } catch (e) {
      error = failure(w, e);
    } finally {
      busy = false;
    }
  }

  async function lockBroker() {
    locking = false;
    busy = true;
    error = "";
    try {
      await agentLockBroker();
      await load();
    } catch (e) {
      error = failure(w, e);
    } finally {
      busy = false;
    }
  }

  const HOW = {
    http: "FigLock makes the request and adds the secret. The program never sees it.",
    run: "The secret goes into the environment of a program FigLock starts.",
    reveal: "The program is given the secret itself.",
  };

  const left = (secs: number | null) => {
    if (secs === null) return null;
    if (secs < 60) return `${secs} s left`;
    if (secs < 3600) return `${Math.ceil(secs / 60)} min left`;
    return `${Math.ceil(secs / 3600)} h left`;
  };

  const when = (ms: number) =>
    new Date(ms).toLocaleString([], {
      year: "numeric",
      month: "short",
      day: "numeric",
      hour: "numeric",
      minute: "2-digit",
      second: "2-digit",
    });

  const matches = (r: AuditRow, q: string) =>
    [r.item, r.what, r.program, r.programPath]
      .filter((x): x is string => !!x)
      .some((x) => x.toLowerCase().includes(q));

  const q = $derived(filter.trim().toLowerCase());
  const rows = $derived(q ? (audit?.rows ?? []).filter((r) => matches(r, q)) : (audit?.rows ?? []));

  /** The details of a record in a line: what it was for, how, where. */
  function detail(r: AuditRow) {
    const parts = [
      r.what,
      r.mode && `${r.mode}`,
      r.field && `field ${r.field}`,
      r.host && `host ${r.host}`,
      r.code && `refused: ${r.code.replace(/_/g, " ")}`,
      r.reason,
    ];
    return parts.filter(Boolean).join(" - ");
  }
</script>

<div class="grid gap-6">
  <div>
    <h2 id="page-title" tabindex="-1" class="text-(length:--text-md) leading-6 font-semibold">
      Agents
    </h2>
    <p class="text-text-secondary">
      Programs on this Mac, such as AI agents, that you let use a secret. They use it without ever
      reading it unless you allowed a reveal. This page never shows a secret or a token.
    </p>
  </div>

  {#if error}<Alert>{error}</Alert>{/if}

  <section aria-labelledby="grants-title" class="grid gap-3" data-testid="grants">
    <div class="flex flex-wrap items-center justify-between gap-3">
      <h3 id="grants-title" class="font-semibold">Approved now</h3>
      <Button
        onclick={() => (locking = true)}
        disabled={busy || view?.mode !== "hosting" || view?.locked}
      >
        <Icon name="lock" />Lock broker
      </Button>
    </div>

    {#if view === null}
      <p class="text-text-secondary">Checking...</p>
    {:else}
      {#if view.mode === "cli"}
        <Alert tone="warning">
          A broker started in a terminal is answering agents. Use FigLock for agents to see and end
          approvals here.
        </Alert>
      {:else if view.mode === "off"}
        <Alert tone="warning">Agents cannot ask FigLock right now: nothing is answering them.</Alert
        >
      {:else if view.locked}
        <Alert tone="info">
          The broker is locked, so every approval has ended and agents are told so. Lock and unlock
          FigLock to let agents ask again.
        </Alert>
      {/if}

      {#if view.grants.length === 0}
        <p class="rounded-(--radius-md) border border-border bg-surface p-4 text-text-secondary">
          No program is approved right now.
        </p>
      {:else}
        <ul
          class="divide-y divide-border overflow-hidden rounded-(--radius-md) border border-border bg-surface"
        >
          {#each view.grants as g (g.id)}
            <li class="flex flex-wrap items-center gap-3 p-3" data-testid="grant-row">
              <Icon name="bot" class="text-text-tertiary" />
              <div class="min-w-0 flex-1">
                <p class="font-medium">
                  {g.program}
                  <span class="font-normal text-text-secondary">can use</span>
                  {g.what}
                </p>
                <p class="text-(length:--text-sm) text-text-secondary">{HOW[g.mode]}</p>
                <p class="text-(length:--text-xs) break-all text-text-tertiary">
                  {g.programPath}{g.says ? ` - says it is "${g.says}"` : ""}
                </p>
              </div>
              <Badge>{left(g.secondsLeft) ?? g.duration}</Badge>
              <Button onclick={() => revoke(g.id)} disabled={busy}>
                <span class="sr-only">Revoke {g.program} on {g.what}</span><span aria-hidden="true"
                  >Revoke</span
                >
              </Button>
            </li>
          {/each}
        </ul>
      {/if}
    {/if}
  </section>

  <section aria-labelledby="audit-title" class="grid gap-3" data-testid="audit">
    <h3 id="audit-title" class="font-semibold">Activity</h3>
    {#if audit}
      {#if audit.verified}
        <div class="flex items-center gap-2 text-(length:--text-sm) text-text-secondary">
          <Badge tone="success"><Icon name="shield-check" size={14} />Verified</Badge>
          <span data-testid="audit-verified">
            {plural(audit.total, "record", "records")}, none changed.
          </span>
        </div>
      {:else}
        <Alert>
          The audit log failed verification at record {audit.brokenAt}. Someone or something changed
          it, so records from there on are not shown and cannot be trusted.
        </Alert>
      {/if}
      {#if audit.damagedTail}
        <Alert tone="warning">The end of the audit log is incomplete.</Alert>
      {/if}

      <div class="relative max-w-90">
        <Icon
          name="search"
          class="pointer-events-none absolute top-1/2 left-3 -translate-y-1/2 text-text-tertiary"
        />
        <input
          bind:value={filter}
          type="search"
          placeholder="Filter by item or program"
          aria-label="Filter activity by item or program"
          autocomplete="off"
          spellcheck="false"
          class="h-8 w-full rounded-(--radius-sm) border border-border-strong bg-surface pr-3 pl-9 text-text placeholder:text-text-tertiary"
        />
      </div>

      {#if rows.length === 0}
        <p class="rounded-(--radius-md) border border-border bg-surface p-4 text-text-secondary">
          {q ? "No activity matches." : "Nothing has happened yet."}
        </p>
      {:else}
        <ul
          class="divide-y divide-border overflow-hidden rounded-(--radius-md) border border-border bg-surface"
        >
          {#each rows as r (r.seq)}
            <li class="grid gap-0.5 p-3" data-testid="audit-row">
              <p class="flex flex-wrap items-baseline gap-x-2">
                <span class="font-medium">{EVENT_WORDS[r.event] ?? r.event}</span>
                {#if r.program}<span class="text-text-secondary">{r.program}</span>{/if}
                <span class="ml-auto text-(length:--text-xs) text-text-tertiary tabular-nums">
                  #{r.seq} - {when(r.atMs)}
                </span>
              </p>
              {#if detail(r)}
                <p class="text-(length:--text-sm) text-text-secondary">{detail(r)}</p>
              {/if}
            </li>
          {/each}
        </ul>
        {#if audit.total > audit.rows.length && !q}
          <p class="text-(length:--text-xs) text-text-tertiary">
            Showing the newest {audit.rows.length} of {audit.total} records.
          </p>
        {/if}
      {/if}
    {:else}
      <p class="text-text-secondary">Checking...</p>
    {/if}
  </section>
</div>

{#if locking}
  <ConfirmDialog
    title="Lock the broker?"
    body="Every approval ends and agents are told the vault is locked. Lock and unlock FigLock to let them ask again."
    confirm="Lock broker"
    danger
    onconfirm={lockBroker}
    oncancel={() => (locking = false)}
  />
{/if}
