import { render, screen, waitFor, within } from "@testing-library/svelte";
import userEvent from "@testing-library/user-event";
import { beforeEach, expect, test, vi } from "vitest";

/** A stand-in for the app core's setup commands (FIG-434). */
const core = vi.hoisted(() => ({
  vaultState: vi.fn(),
  defaultFolder: vi.fn(),
  chooseFolder: vi.fn(),
  findVault: vi.fn(),
  driveStatus: vi.fn(),
  driveSignIn: vi.fn(),
  driveSignOut: vi.fn(),
  driveCancelSignIn: vi.fn(),
  icloudStatus: vi.fn(),
  createVault: vi.fn(),
  cancelCreate: vi.fn(),
  copyNewSecretKey: vi.fn(),
  saveEmergencyKit: vi.fn(),
  checkKitKey: vi.fn(),
  recoverySkip: vi.fn(),
  finishCreate: vi.fn(),
  openExisting: vi.fn(),
  joinStart: vi.fn(),
  joinAnswered: vi.fn(),
  joinFinish: vi.fn(),
  joinCancel: vi.fn(),
  turnTouchIdOnAfterSetup: vi.fn(),
  forgetSetupKey: vi.fn(),
  unlock: vi.fn(),
  turnAutofillOn: vi.fn(),
  openAutofillSettings: vi.fn(),
}));

/** The app core's auto-lock event, fired by a test. */
const autoLock = vi.hoisted(() => ({ fire: () => {} }));

vi.mock("./vault", () => ({
  onAutoLock: (handler: () => void) => {
    autoLock.fire = handler;
    return Promise.resolve(() => {});
  },
  activity: () => Promise.resolve(),
  lock: () => Promise.resolve(),
  errorOf: (e: unknown) => e,
  ...core,
}));
vi.mock("./credentials", () => ({ endRotation: vi.fn() }));
vi.mock("./sync", async (original) => ({
  ...(await original<typeof import("./sync")>()),
  onSynced: () => Promise.resolve(() => {}),
}));
vi.mock("./items", async (original) => ({
  ...(await original<typeof import("./items")>()),
  listItems: () => Promise.resolve([]),
  listDeleted: () => Promise.resolve([]),
}));

import App from "./App.svelte";

const KEY = "FL1-ABCD-EFGH-JKMN-PQRS-TVWX-YZ23-4567-89AB";
const PW = "correct horse battery 42";
const NONE = { phase: "none", version: "9.9.9", quickUnlock: false, touchAvailable: true };
const UNLOCKED = {
  ...NONE,
  phase: "unlocked",
  autolockSecs: 300,
  removedAtMs: null,
  pendingKit: null,
  autofill: { available: false, on: false, published: false },
};

beforeEach(() => {
  HTMLDialogElement.prototype.showModal = function () {
    this.setAttribute("open", "");
  };
  HTMLDialogElement.prototype.close = function () {
    this.removeAttribute("open");
  };
  vi.clearAllMocks();
  core.vaultState.mockResolvedValue(NONE);
  core.defaultFolder.mockResolvedValue({ path: "/Users/test/FigLock/vault", hasVault: false });
  core.chooseFolder.mockResolvedValue(null);
  core.findVault.mockResolvedValue(true);
  core.driveStatus.mockResolvedValue({ canSignIn: true, signedIn: false });
  core.icloudStatus.mockResolvedValue({
    available: true,
    ready: true,
    folderExists: true,
    help: null,
  });
  core.createVault.mockResolvedValue({ secretKey: KEY });
  core.saveEmergencyKit.mockResolvedValue(true);
  core.copyNewSecretKey.mockResolvedValue(30);
  core.checkKitKey.mockResolvedValue(true);
  core.recoverySkip.mockResolvedValue(undefined);
  core.finishCreate.mockResolvedValue(UNLOCKED);
  core.openExisting.mockResolvedValue(UNLOCKED);
  core.joinCancel.mockResolvedValue(undefined);
  core.cancelCreate.mockResolvedValue(undefined);
  core.forgetSetupKey.mockResolvedValue(undefined);
});

async function pasteKey(user: ReturnType<typeof userEvent.setup>) {
  await user.click(screen.getByLabelText("Secret Key group 1 of 8"));
  await user.paste(KEY);
}

/** Open a vault from a folder on this Mac, all the way into it. */
async function openFromFolder(user: ReturnType<typeof userEvent.setup>) {
  core.chooseFolder.mockResolvedValue("/Users/test/Vault");
  await user.click(screen.getByRole("button", { name: "Open from a folder on this Mac" }));
  await screen.findByText("Found a vault in that folder");
  await pasteKey(user);
  await user.type(screen.getByLabelText("Password", { exact: true }), PW);
  await user.click(screen.getByRole("button", { name: "Open vault" }));
  await waitFor(() => expect(core.openExisting).toHaveBeenCalledTimes(1));
}

async function toOpen() {
  const user = userEvent.setup();
  render(App);
  await user.click(await screen.findByRole("button", { name: "Open an existing vault" }));
  await screen.findByRole("heading", { name: "Open an existing vault" });
  return user;
}

// ---- create ----

test("the password has an eye that shows what was typed, and the confirm field has none", async () => {
  const user = userEvent.setup();
  render(App);
  await user.click(await screen.findByRole("button", { name: "Create a new vault" }));
  const field = (await screen.findByLabelText("Password")) as HTMLInputElement;
  expect(field.type).toBe("password");
  await user.click(screen.getByRole("button", { name: "Show password" }));
  expect(field.type).toBe("text");
  expect(screen.getAllByRole("button", { name: /Show password|Hide password/ })).toHaveLength(1);
});

test("a new vault goes in FigLock's folder unless the location is changed", async () => {
  core.chooseFolder.mockResolvedValue("/Users/test/Dropbox/FigLock");
  const user = userEvent.setup();
  render(App);
  await user.click(await screen.findByRole("button", { name: "Create a new vault" }));
  await user.type(await screen.findByLabelText("Password"), PW);
  await user.type(screen.getByLabelText("Confirm password"), PW);
  await user.click(screen.getByRole("button", { name: "Continue" }));
  await waitFor(() => expect(core.createVault).toHaveBeenCalledTimes(1));
  expect(core.createVault).toHaveBeenLastCalledWith({ path: "/Users/test/FigLock/vault" }, PW);

  // Back drops the vault made in memory, then another location is chosen.
  await user.click(await screen.findByRole("button", { name: "Back" }));
  expect(core.cancelCreate).toHaveBeenCalled();
  await user.click(await screen.findByRole("button", { name: "Change location" }));
  const panel = await screen.findByTestId("location");
  expect(within(panel).getByText(/Default: \/Users\/test\/FigLock\/vault/)).toBeTruthy();
  await user.click(within(panel).getByRole("button", { name: "Choose..." }));
  await user.click(await within(panel).findByRole("button", { name: "Done" }));
  expect(screen.getByText("/Users/test/Dropbox/FigLock")).toBeTruthy();
  await user.click(screen.getByRole("button", { name: "Continue" }));
  await waitFor(() => expect(core.createVault).toHaveBeenCalledTimes(2));
  expect(core.createVault).toHaveBeenLastCalledWith({ path: "/Users/test/Dropbox/FigLock" }, PW);
});

test("a vault already in FigLock's folder is offered instead of making a second one there", async () => {
  core.defaultFolder.mockResolvedValue({ path: "/Users/test/FigLock/vault", hasVault: true });
  const user = userEvent.setup();
  render(App);
  await user.click(await screen.findByRole("button", { name: "Create a new vault" }));
  expect(await screen.findByText(/already a vault in FigLock's folder/)).toBeTruthy();
  expect((screen.getByRole("button", { name: "Continue" }) as HTMLButtonElement).disabled).toBe(
    true,
  );
  await user.click(screen.getByRole("button", { name: "Open that vault" }));
  expect(await screen.findByText("Found a vault on this Mac")).toBeTruthy();
  expect(core.findVault).toHaveBeenCalledWith({ path: "/Users/test/FigLock/vault" });
});

test("the Secret Key can be copied, and Continue waits for the download", async () => {
  const user = userEvent.setup();
  render(App);
  await user.click(await screen.findByRole("button", { name: "Create a new vault" }));
  await user.type(await screen.findByLabelText("Password"), PW);
  await user.type(screen.getByLabelText("Confirm password"), PW);
  await user.click(screen.getByRole("button", { name: "Continue" }));
  await screen.findByText("Step 2 of 4");
  const next = screen.getByRole("button", { name: "I saved it, continue" }) as HTMLButtonElement;
  expect(next.disabled).toBe(true);
  await user.click(screen.getByRole("button", { name: "Copy" }));
  expect(core.copyNewSecretKey).toHaveBeenCalledTimes(1);
  expect(next.disabled).toBe(true);
  await user.click(screen.getByRole("button", { name: "Download Secret Key" }));
  await waitFor(() => expect(next.disabled).toBe(false));
  await user.click(next);
  expect(await screen.findByText("Step 3 of 4")).toBeTruthy();
});

test("after setup the vault offers Touch ID and AutoFill once, with no password asked", async () => {
  core.turnTouchIdOnAfterSetup.mockResolvedValue({
    ...UNLOCKED,
    quickUnlock: true,
    autofill: { available: true, on: false, published: false },
  });
  core.turnAutofillOn.mockResolvedValue({
    ...UNLOCKED,
    quickUnlock: true,
    autofill: { available: true, on: true, published: true },
  });
  core.openAutofillSettings.mockResolvedValue(undefined);
  core.chooseFolder.mockResolvedValue("/Users/test/Vault");
  const user = await toOpen();
  // No vault in FigLock's folder, so the picker opens at once.
  await user.click(screen.getByRole("button", { name: "Open from a folder on this Mac" }));
  await screen.findByText("Found a vault in that folder");
  expect(core.chooseFolder).toHaveBeenCalledTimes(1);
  await pasteKey(user);
  await user.type(screen.getByLabelText("Password", { exact: true }), PW);
  await user.click(screen.getByRole("button", { name: "Open vault" }));
  await waitFor(() =>
    expect(core.openExisting).toHaveBeenCalledWith({ path: "/Users/test/Vault" }, PW, KEY, false),
  );

  const dialog = await screen.findByRole("dialog", { name: "Finish setting up this Mac" });
  // AutoFill unlocks with Touch ID, so it waits for it.
  const autofillRow = within(dialog).getByTestId("setup-autofill");
  expect(
    (within(autofillRow).getByRole("button", { name: "Turn on" }) as HTMLButtonElement).disabled,
  ).toBe(true);
  await user.click(
    within(within(dialog).getByTestId("setup-touch-id")).getByRole("button", { name: "Turn on" }),
  );
  expect(core.turnTouchIdOnAfterSetup).toHaveBeenCalledTimes(1);
  expect(await within(dialog).findByText("On")).toBeTruthy();
  await user.click(within(autofillRow).getByRole("button", { name: "Turn on" }));
  await waitFor(() => expect(core.turnAutofillOn).toHaveBeenCalledTimes(1));
  expect(core.openAutofillSettings).toHaveBeenCalledTimes(1);
  await user.click(within(dialog).getByRole("button", { name: "Done" }));
  await waitFor(() => expect(screen.queryByRole("dialog")).toBeNull());
});

test("the prompt is not shown when Touch ID and AutoFill are already on", async () => {
  core.openExisting.mockResolvedValue({
    ...UNLOCKED,
    quickUnlock: true,
    autofill: { available: true, on: true, published: true },
  });
  const user = await toOpen();
  await openFromFolder(user);
  expect(await screen.findByRole("button", { name: "Settings" })).toBeTruthy();
  expect(screen.queryByRole("dialog")).toBeNull();
  expect(core.forgetSetupKey).toHaveBeenCalledTimes(1);
});

test("Not now drops the key kept for Touch ID", async () => {
  const user = await toOpen();
  await openFromFolder(user);
  const dialog = await screen.findByRole("dialog", { name: "Finish setting up this Mac" });
  await user.click(within(dialog).getByRole("button", { name: "Not now" }));
  await waitFor(() => expect(screen.queryByRole("dialog")).toBeNull());
  expect(core.forgetSetupKey).toHaveBeenCalledTimes(1);
  expect(core.turnTouchIdOnAfterSetup).not.toHaveBeenCalled();
});

test("after a lock, an ordinary unlock does not bring the prompt back", async () => {
  const user = await toOpen();
  await openFromFolder(user);
  await screen.findByRole("dialog", { name: "Finish setting up this Mac" });

  // The vault locks by itself while the prompt is still open.
  core.vaultState.mockResolvedValue({ ...UNLOCKED, phase: "locked", secretKeyKept: true });
  autoLock.fire();
  await user.type(await screen.findByLabelText("Password"), PW);
  core.unlock.mockResolvedValue(UNLOCKED);
  await user.click(screen.getByRole("button", { name: "Unlock" }));
  expect(await screen.findByRole("button", { name: "Settings" })).toBeTruthy();
  expect(screen.queryByRole("dialog")).toBeNull();
});

// ---- open ----

test("the open screen has pairing, Google Drive and iCloud Drive, and a folder only as a link", async () => {
  await toOpen();
  expect(screen.getByTestId("source-pair")).toBeTruthy();
  expect(screen.getByTestId("source-drive")).toBeTruthy();
  expect(await screen.findByTestId("source-icloud")).toBeTruthy();
  expect(screen.getByRole("button", { name: "Open from a folder on this Mac" })).toBeTruthy();
});

test("Google Drive signs in first, then finds the vault and opens it with sync on", async () => {
  core.driveSignIn.mockResolvedValue({ canSignIn: true, signedIn: true });
  const user = await toOpen();
  await user.click(screen.getByTestId("source-drive"));
  await user.click(await screen.findByRole("button", { name: "Continue with Google" }));
  expect(await screen.findByText("Found your vault in Google Drive")).toBeTruthy();
  expect(core.findVault).toHaveBeenCalledWith({ drive: true });
  await pasteKey(user);
  await user.type(screen.getByLabelText("Password", { exact: true }), PW);
  await user.click(screen.getByRole("button", { name: "Open vault" }));
  await waitFor(() =>
    expect(core.openExisting).toHaveBeenCalledWith({ drive: true }, PW, KEY, false),
  );
});

test("while the browser sign-in is open the window says so and can cancel it", async () => {
  let finish: (v: unknown) => void = () => {};
  core.driveSignIn.mockReturnValue(new Promise((r) => (finish = r)));
  core.driveCancelSignIn.mockResolvedValue(undefined);
  const user = await toOpen();
  await user.click(screen.getByTestId("source-drive"));
  await user.click(await screen.findByRole("button", { name: "Continue with Google" }));
  expect(await screen.findByText(/Your browser opened Google/)).toBeTruthy();
  await user.click(screen.getByRole("button", { name: "Cancel" }));
  expect(core.driveCancelSignIn).toHaveBeenCalled();
  finish({ canSignIn: true, signedIn: false });
});

test("a failed sign-in says why and lets the person try again", async () => {
  core.driveSignIn.mockRejectedValue({
    code: "drive_sign_in",
    message: "The sign-in was not finished in time.",
  });
  const user = await toOpen();
  await user.click(screen.getByTestId("source-drive"));
  await user.click(await screen.findByRole("button", { name: "Continue with Google" }));
  expect(await screen.findByText("The sign-in was not finished in time.")).toBeTruthy();
  expect(screen.getByRole("button", { name: "Continue with Google" })).toBeTruthy();
});

test("a build without a Google client says so instead of offering a sign-in", async () => {
  core.driveStatus.mockResolvedValue({ canSignIn: false, signedIn: false });
  const user = await toOpen();
  await user.click(screen.getByTestId("source-drive"));
  expect(await screen.findByText(/cannot sign in to Google/)).toBeTruthy();
  expect(screen.queryByRole("button", { name: "Continue with Google" })).toBeNull();
});

test("a Drive with no vault is never a dead end", async () => {
  core.driveStatus.mockResolvedValue({ canSignIn: true, signedIn: true });
  core.findVault.mockResolvedValueOnce(false);
  core.driveSignOut.mockResolvedValue({ revoked: true });
  const user = await toOpen();
  await user.click(screen.getByTestId("source-drive"));
  expect(await screen.findByText("There is no FigLock vault here.")).toBeTruthy();
  await user.click(screen.getByRole("button", { name: "Try again" }));
  expect(await screen.findByText("Found your vault in Google Drive")).toBeTruthy();
  core.driveStatus.mockResolvedValue({ canSignIn: true, signedIn: false });
  await user.click(screen.getByRole("button", { name: "Use another account" }));
  expect(await screen.findByRole("button", { name: "Continue with Google" })).toBeTruthy();
  expect(core.driveSignOut).toHaveBeenCalled();
});

test("a sign-out Google could not confirm says how to remove the access", async () => {
  core.driveStatus.mockResolvedValue({ canSignIn: true, signedIn: true });
  core.driveSignOut.mockResolvedValue({ revoked: false });
  const user = await toOpen();
  await user.click(screen.getByTestId("source-drive"));
  await screen.findByText("Found your vault in Google Drive");
  core.driveStatus.mockResolvedValue({ canSignIn: true, signedIn: false });
  await user.click(screen.getByRole("button", { name: "Use another account" }));
  expect(await screen.findByRole("button", { name: "Continue with Google" })).toBeTruthy();
  expect(screen.getByText(/Google could not be reached/)).toBeTruthy();
});

test("a sign-out that fails says why on the open screen", async () => {
  core.driveStatus.mockResolvedValue({ canSignIn: true, signedIn: true });
  core.driveSignOut.mockRejectedValue({ code: "failed", message: "Could not sign out of Google." });
  const user = await toOpen();
  await user.click(screen.getByTestId("source-drive"));
  await screen.findByText("Found your vault in Google Drive");
  await user.click(screen.getByRole("button", { name: "Use another account" }));
  expect(await screen.findByText("Could not sign out of Google.")).toBeTruthy();
});

test("iCloud Drive opens with no folder to pick, and says when the vault has not arrived", async () => {
  core.findVault.mockRejectedValueOnce({
    code: "failed",
    message: "The vault has not arrived from iCloud Drive yet.",
  });
  const user = await toOpen();
  await user.click(await screen.findByTestId("source-icloud"));
  expect(await screen.findByText(/has not arrived from iCloud Drive/)).toBeTruthy();
  await user.click(screen.getByRole("button", { name: "Try again" }));
  expect(await screen.findByText("Found your vault in iCloud Drive")).toBeTruthy();
  await pasteKey(user);
  await user.type(screen.getByLabelText("Password", { exact: true }), PW);
  await user.click(screen.getByRole("button", { name: "Open vault" }));
  await waitFor(() =>
    expect(core.openExisting).toHaveBeenCalledWith({ icloud: true }, PW, KEY, false),
  );
});

test("iCloud Drive that is off says what to switch on", async () => {
  core.icloudStatus.mockResolvedValue({
    available: true,
    ready: false,
    folderExists: false,
    help: "Turn on iCloud Drive in System Settings.",
  });
  const user = await toOpen();
  await user.click(await screen.findByTestId("source-icloud"));
  expect(await screen.findByText("Turn on iCloud Drive in System Settings.")).toBeTruthy();
  expect(core.findVault).not.toHaveBeenCalled();
});

test("a vault in FigLock's folder is offered, and another folder can be chosen", async () => {
  core.defaultFolder.mockResolvedValue({ path: "/Users/test/FigLock/vault", hasVault: true });
  const user = await toOpen();
  await user.click(screen.getByRole("button", { name: "Open from a folder on this Mac" }));
  expect(await screen.findByText("Found a vault on this Mac")).toBeTruthy();
  expect(core.chooseFolder).not.toHaveBeenCalled();
  core.chooseFolder.mockResolvedValue("/Users/test/Other");
  await user.click(screen.getByRole("button", { name: "Choose another folder" }));
  expect(await screen.findByText("Found a vault in that folder")).toBeTruthy();
  await waitFor(() =>
    expect(core.findVault).toHaveBeenLastCalledWith({ path: "/Users/test/Other" }),
  );
});

// ---- pairing ----

async function toPairCode(user: ReturnType<typeof userEvent.setup>) {
  await user.click(screen.getByTestId("source-pair"));
  await user.click(await screen.findByTestId("pair-icloud"));
  await screen.findByRole("heading", { name: "Enter the invite code" });
  await user.type(screen.getByLabelText("Invite code"), "ABCD-EFGH-JKMN-PQRS-TVWX");
  await user.type(screen.getByLabelText("Password", { exact: true }), PW);
}

test("pairing asks for the code and password together and opens the vault once approved", async () => {
  core.joinStart.mockResolvedValue("K7M 2QX");
  core.joinAnswered.mockResolvedValue(true);
  core.joinFinish.mockResolvedValue(UNLOCKED);
  const user = await toOpen();
  await toPairCode(user);
  await user.click(screen.getByRole("button", { name: "Request to join" }));
  expect((await screen.findByTestId("fingerprint")).textContent?.trim()).toBe("K7M 2QX");
  expect(core.joinStart).toHaveBeenCalledWith({ icloud: true }, "ABCD-EFGH-JKMN-PQRS-TVWX");
  await waitFor(() => expect(core.joinFinish).toHaveBeenCalledWith(PW, false), { timeout: 4000 });
});

test("pairing through iCloud Drive that is off says what to switch on before the code is typed", async () => {
  core.icloudStatus.mockResolvedValue({
    available: true,
    ready: false,
    folderExists: false,
    help: "Turn on iCloud Drive in System Settings.",
  });
  const user = await toOpen();
  await user.click(screen.getByTestId("source-pair"));
  await user.click(await screen.findByTestId("pair-icloud"));
  expect(await screen.findByText("Turn on iCloud Drive in System Settings.")).toBeTruthy();
  expect(screen.queryByLabelText("Invite code")).toBeNull();
  core.icloudStatus.mockResolvedValue({
    available: true,
    ready: true,
    folderExists: true,
    help: null,
  });
  await user.click(screen.getByRole("button", { name: "Check again" }));
  expect(await screen.findByRole("heading", { name: "Enter the invite code" })).toBeTruthy();
  expect(core.joinStart).not.toHaveBeenCalled();
});

test("a wrong password after approval asks for it again without a new code", async () => {
  core.joinStart.mockResolvedValue("K7M 2QX");
  core.joinAnswered.mockResolvedValue(true);
  core.joinFinish
    .mockRejectedValueOnce({
      code: "wrong_credentials",
      message: "That password is not right. Try again.",
    })
    .mockResolvedValueOnce(UNLOCKED);
  const user = await toOpen();
  await toPairCode(user);
  await user.click(screen.getByRole("button", { name: "Request to join" }));
  expect(
    await screen.findByText("That password is not right. Try again.", {}, { timeout: 4000 }),
  ).toBeTruthy();
  const field = screen.getByLabelText("Password", { exact: true });
  await user.clear(field);
  await user.type(field, "the right one 42");
  await user.click(screen.getByRole("button", { name: "Open vault" }));
  await waitFor(() => expect(core.joinFinish).toHaveBeenLastCalledWith("the right one 42", false));
  expect(core.joinStart).toHaveBeenCalledTimes(1);
});

test("pairing through Google Drive signs in first", async () => {
  core.driveSignIn.mockResolvedValue({ canSignIn: true, signedIn: true });
  const user = await toOpen();
  await user.click(screen.getByTestId("source-pair"));
  await user.click(await screen.findByTestId("pair-drive"));
  await user.click(await screen.findByRole("button", { name: "Continue with Google" }));
  expect(await screen.findByRole("heading", { name: "Enter the invite code" })).toBeTruthy();
  expect(screen.getByText("Google Drive")).toBeTruthy();
});
