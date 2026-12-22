import { render, screen, within } from "@testing-library/svelte";
import userEvent from "@testing-library/user-event";
import { beforeEach, expect, test, vi } from "vitest";

import type { SyncView } from "./sync";

/** A stand-in for the app core's remove commands (FIG-310, ADR-0051). */
const core = vi.hoisted(() => ({
  removeVaultFromMac: vi.fn(),
  deleteVaultEverywhere: vi.fn(),
  syncStatus: vi.fn(),
  onSynced: vi.fn(),
  listItems: vi.fn(),
  lock: vi.fn(),
  vaultState: vi.fn(),
}));

vi.mock("./sync", async (original) => ({
  ...(await original<typeof import("./sync")>()),
  syncStatus: core.syncStatus,
  onSynced: core.onSynced,
}));
vi.mock("./items", async (original) => ({
  ...(await original<typeof import("./items")>()),
  listItems: core.listItems,
  listDeleted: () => Promise.resolve([]),
}));
vi.mock("./vault", async (original) => ({
  ...(await original<typeof import("./vault")>()),
  errorOf: (e: unknown) => e,
  lock: core.lock,
  vaultState: core.vaultState,
  removeVaultFromMac: core.removeVaultFromMac,
  deleteVaultEverywhere: core.deleteVaultEverywhere,
}));

import Workspace from "./Workspace.svelte";

const view = (remotes: SyncView["remotes"]): SyncView => ({
  enabled: remotes.length > 0,
  state: remotes.length ? "idle" : "off",
  signedIn: false,
  signedInSecsAgo: null,
  signedInAs: null,
  canSignIn: true,
  lastSyncSecsAgo: null,
  message: null,
  fork: false,
  needsUnlock: false,
  removed: false,
  localFolder: null,
  remotes,
  icloud: { available: false, ready: false, folderExists: false, help: null },
});

const remote = (id: string, kind: "drive" | "icloud", name: string) => ({
  id,
  kind,
  name,
  path: null,
  state: "idle" as const,
  lastSyncSecsAgo: 5,
  message: null,
});

beforeEach(() => {
  HTMLDialogElement.prototype.showModal = function () {
    this.setAttribute("open", "");
  };
  vi.clearAllMocks();
  core.lock.mockResolvedValue(undefined);
  core.listItems.mockResolvedValue([]);
  core.onSynced.mockResolvedValue(() => {});
  core.vaultState.mockResolvedValue({ secretKeyKept: false, secretKeyProtection: null });
  core.syncStatus.mockResolvedValue(
    view([remote("drive", "drive", "Google Drive"), remote("icloud", "icloud", "iCloud Drive")]),
  );
});

async function toRemove() {
  const user = userEvent.setup();
  const onlocked = vi.fn();
  render(Workspace, { onlock: vi.fn(), onlocked });
  await user.click(await screen.findByRole("button", { name: "Settings" }));
  await user.click(await screen.findByTestId("settings-remove"));
  await screen.findByRole("heading", { name: "Remove this vault" });
  return Object.assign(user, { onlocked });
}

test("both ways to remove the vault are offered, worded differently", async () => {
  await toRemove();
  expect(screen.getByRole("button", { name: "Remove from this Mac" })).toBeTruthy();
  expect(screen.getByRole("button", { name: "Delete everywhere" })).toBeTruthy();
  expect(screen.getByText(/stays in your sync places/)).toBeTruthy();
});

test("removing from this Mac asks first, deletes nothing when cancelled, then starts over", async () => {
  const user = await toRemove();
  await user.click(screen.getByRole("button", { name: "Remove from this Mac" }));
  const dialog = await screen.findByRole("dialog", { name: "Remove this vault from this Mac?" });
  await user.click(within(dialog).getByRole("button", { name: "Cancel" }));
  expect(core.removeVaultFromMac).not.toHaveBeenCalled();

  core.removeVaultFromMac.mockResolvedValue(undefined);
  await user.click(screen.getByRole("button", { name: "Remove from this Mac" }));
  const again = await screen.findByRole("dialog");
  await user.click(within(again).getByRole("button", { name: "Remove from this Mac" }));
  expect(core.removeVaultFromMac).toHaveBeenCalledWith(true);
  expect(core.deleteVaultEverywhere).not.toHaveBeenCalled();
  await vi.waitFor(() => expect(core.vaultState).toHaveBeenCalled());
});

test("deleting everywhere names every place and stays off until the phrase is typed", async () => {
  const user = await toRemove();
  await user.click(screen.getByRole("button", { name: "Delete everywhere" }));
  const dialog = await screen.findByRole("dialog", { name: "Delete this vault everywhere?" });
  expect(within(dialog).getByText("Deleted from Google Drive.")).toBeTruthy();
  expect(within(dialog).getByText("Deleted from iCloud Drive.")).toBeTruthy();
  const submit = within(dialog).getByRole("button", { name: "Delete everywhere" });
  expect((submit as HTMLButtonElement).disabled).toBe(true);

  await user.type(within(dialog).getByLabelText(/Type "delete vault everywhere"/), "delete vault");
  expect((submit as HTMLButtonElement).disabled).toBe(true);
  await user.type(within(dialog).getByLabelText(/Type "delete vault everywhere"/), " everywhere");
  expect((submit as HTMLButtonElement).disabled).toBe(false);

  core.deleteVaultEverywhere.mockResolvedValue(undefined);
  await user.click(submit);
  expect(core.deleteVaultEverywhere).toHaveBeenCalledWith("delete vault everywhere");
  expect(core.removeVaultFromMac).not.toHaveBeenCalled();
});

test("a failed deletion is shown in the dialog and the vault stays open", async () => {
  const user = await toRemove();
  await user.click(screen.getByRole("button", { name: "Delete everywhere" }));
  const dialog = await screen.findByRole("dialog");
  core.deleteVaultEverywhere.mockRejectedValue({
    code: "drive_sign_in",
    message: "Sign in to Google first. Nothing was deleted.",
  });
  await user.type(
    within(dialog).getByLabelText(/Type "delete vault everywhere"/),
    "delete vault everywhere",
  );
  await user.click(within(dialog).getByRole("button", { name: "Delete everywhere" }));
  expect(await within(dialog).findByText(/Nothing was deleted/)).toBeTruthy();
  expect(screen.getByRole("dialog")).toBeTruthy();
});
