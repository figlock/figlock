import { invoke } from "@tauri-apps/api/core";
import { listen } from "@tauri-apps/api/event";

/** What a request card shows. The two `unchecked` fields were chosen by the asking program (ADR-0040). */
export type AgentCard = {
  id: number;
  program: string;
  programPath: string;
  /** The path is absolute and came from the system; otherwise it must not be called checked. */
  programVerified: boolean;
  startedBy: string[];
  /** What the program calls itself. Not checked. */
  says: string | null;
  /** Why it says it asks. Not checked. */
  reason: string | null;
  wants: string;
  how: string;
  duration: string;
  loud: string[];
  seconds: number;
};

export type Decided = "approved" | "not_approved" | "gone";

export const agentRequests = () => invoke<AgentCard[]>("agent_requests");

/** Approve opens the system Touch ID prompt and resolves when it ends; only an accepted prompt allows. */
export const agentDecide = (id: number, approve: boolean) =>
  invoke<Decided>("agent_decide", { id, approve });

export const onAgentRequest = (handler: (card: AgentCard) => void) =>
  listen<AgentCard>("figlock://agent-request", (e) => handler(e.payload));

export const onAgentDone = (handler: (id: number) => void) =>
  listen<number>("figlock://agent-request-done", (e) => handler(e.payload));

/** One approval still in force. There is never a token or a secret in it. */
export type GrantRow = {
  /** What Revoke names. */
  id: string;
  program: string;
  programPath: string;
  /** What the program calls itself. Not checked. */
  says: string | null;
  /** What it may use, in words: an item's title, a tag, or the whole vault. */
  what: string;
  scope: "item" | "tag" | "vault" | "name";
  how: string;
  mode: "http" | "run" | "reveal";
  duration: string;
  /** Seconds left, or null when it lasts until the broker locks. */
  secondsLeft: number | null;
};

export type AgentsView = {
  /** Who answers agents: this window, a broker started in a terminal, or nobody. */
  mode: "off" | "hosting" | "cli";
  /** The broker was locked: agents are told so until the next unlock. */
  locked: boolean;
  grants: GrantRow[];
};

export type AuditRow = {
  seq: number;
  atMs: number;
  event: string;
  program: string | null;
  programPath: string | null;
  what: string | null;
  /** The item's title, when the record names one. */
  item: string | null;
  host: string | null;
  field: string | null;
  mode: string | null;
  reason: string | null;
  code: string | null;
};

export type AuditView = {
  verified: boolean;
  /** The record that failed verification; later ones are not shown. */
  brokenAt: number | null;
  damagedTail: boolean;
  total: number;
  /** Newest first. */
  rows: AuditRow[];
};

export const agentsView = () => invoke<AgentsView>("agents");
/** Ends one approval now. Resolves false when it had already ended. */
export const agentRevoke = (id: string) => invoke<boolean>("agent_revoke", { id });
/** Ends every approval; agents are told `locked` until the next unlock. */
export const agentLockBroker = () => invoke<void>("agent_lock_broker");
export const agentAudit = () => invoke<AuditView>("agent_audit");

/** The audit log's events, in the words the page uses. */
export const EVENT_WORDS: Record<string, string> = {
  "broker.start": "Broker started",
  "broker.lock": "Broker locked",
  "conn.refused": "Connection refused",
  "grant.requested": "Asked for approval",
  "grant.approved": "Approved",
  "grant.denied": "Not approved",
  "grant.revoked": "Approval ended",
  "grant.expired": "Approval ran out",
  "use.allowed": "Used a secret",
  "use.refused": "Use refused",
  "sync.failed": "Sync failed",
};
