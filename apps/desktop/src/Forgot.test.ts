import { render, screen, waitFor } from "@testing-library/svelte";
import userEvent from "@testing-library/user-event";
import { beforeEach, expect, test, vi } from "vitest";

import type { RecoveryMaterial } from "./vault";

/** A stand-in for the app core's "I forgot my password" commands. */
const core = vi.hoisted(() => ({
  forgotFind: vi.fn(),
  forgotPrepare: vi.fn(),
  forgotCommit: vi.fn(),
  forgotCancel: vi.fn(),
  formatKeyInput: vi.fn(async (text: string, caret: number) => ({ text, caret })),
  checkKitKey: vi.fn(),
  recoveryPrepare: vi.fn(),
  recoveryCheck: vi.fn(),
  recoveryCancel: vi.fn(),
  saveRecoveryKit: vi.fn(),
  saveEmergencyKit: vi.fn(),
}));

vi.mock("./vault", () => ({
  vaultState: () =>
    Promise.resolve({
      phase: "none",
      version: "9.9.9",
      quickUnlock: false,
      touchAvailable: false,
      autolockSecs: 300,
    }),
  onAutoLock: () => Promise.resolve(() => {}),
  activity: () => Promise.resolve(),
  lock: () => Promise.resolve(),
  defaultFolder: () => Promise.resolve({ path: "/Users/test/FigLock/vault", hasVault: false }),
  findVault: () => Promise.resolve(true),
  icloudStatus: () =>
    Promise.resolve({ available: false, ready: false, folderExists: false, help: null }),
  chooseFolder: () => Promise.resolve("/Users/test/Vault"),
  driveStatus: () => Promise.resolve({ canSignIn: false, signedIn: false }),
  driveSignIn: vi.fn(),
  driveSignOut: vi.fn(),
  errorOf: (e: unknown) => e,
  ...core,
}));
vi.mock("./credentials", () => ({ endRotation: vi.fn() }));
vi.mock("./items", async (original) => ({
  ...(await original<typeof import("./items")>()),
  listItems: () => Promise.resolve([]),
  listDeleted: () => Promise.resolve([]),
}));

import App from "./App.svelte";

const CODE = "FLR1-5EV5-92S1-ZY3E-13NH-6AWA-FE6K-ZBQ1-VK55-EA1P-MHKR-J3GY-ZTAF-1V86-DRWY";
const NEW_KEY = "FL1-ABCD-EFGH-JKMN-PQRS-TVWX-YZ23-4567-89AB";
const PASSWORD = "a brand new passphrase 42";
const found = {
  name: "Personal",
  items: 12,
  lastChangeMs: Date.now() - 3 * 86_400_000,
  devices: 2,
};
const material: RecoveryMaterial = { code: CODE };

beforeEach(() => {
  vi.clearAllMocks();
  core.forgotFind.mockResolvedValue(found);
  core.forgotPrepare.mockResolvedValue({ secretKey: NEW_KEY });
  core.forgotCommit.mockResolvedValue({ phase: "unlocked", version: "9.9.9" });
  core.forgotCancel.mockResolvedValue(undefined);
  core.checkKitKey.mockResolvedValue(true);
  core.recoveryPrepare.mockResolvedValue(material);
  core.recoveryCheck.mockResolvedValue(true);
  core.recoveryCancel.mockResolvedValue(undefined);
  core.saveEmergencyKit.mockResolvedValue(true);
  core.saveRecoveryKit.mockResolvedValue(true);
});

async function toForgot() {
  const user = userEvent.setup();
  render(App);
  // The way in is beside the password, once the vault was found: the place is already known (FIG-434).
  await user.click(await screen.findByRole("button", { name: "Open an existing vault" }));
  await user.click(await screen.findByRole("button", { name: "Open from a folder on this Mac" }));
  await user.click(await screen.findByRole("button", { name: "Forgot your password?" }));
  await screen.findByRole("heading", { name: "I forgot my password" });
  expect(screen.queryByRole("radiogroup")).toBeNull();
  return user;
}

test("what is typed in the Recovery Key field is shaped by the core and the caret follows", async () => {
  core.formatKeyInput.mockImplementationOnce(async () => ({ text: "FLR1-ABCD", caret: 9 }));
  const user = await toForgot();
  const field = screen.getByLabelText<HTMLInputElement>("Recovery Key");
  await user.type(field, "x");
  await waitFor(() => expect(field.value).toBe("FLR1-ABCD"));
  expect(core.formatKeyInput).toHaveBeenCalledWith("x", 1);
  expect(field.selectionStart).toBe(9);
});

async function openWithCode(user: ReturnType<typeof userEvent.setup>) {
  await user.type(screen.getByLabelText("Recovery Key"), CODE);
  await user.click(screen.getByRole("button", { name: "Continue" }));
  await screen.findByText("Found your vault");
}

async function newPassword(user: ReturnType<typeof userEvent.setup>) {
  await user.type(screen.getByLabelText("New password"), PASSWORD);
  await user.type(screen.getByLabelText("Repeat new password"), PASSWORD);
  await user.click(screen.getByRole("button", { name: "Continue" }));
  await screen.findByText("Make a new Recovery Key?");
}

test("a code opens the vault, shows what was found and asks for a new password", async () => {
  const user = await toForgot();
  await openWithCode(user);
  expect(core.forgotFind).toHaveBeenCalledWith({ path: "/Users/test/Vault" }, CODE);
  const summary = screen.getByTestId("found").textContent ?? "";
  expect(summary).toContain("Personal");
  expect(summary).toContain("12 items");
  expect(summary).toContain("last changed 3 days ago");
  expect(summary).toContain("2 other devices");

  // Mismatched and short passwords go nowhere.
  await user.type(screen.getByLabelText("New password"), "short");
  await user.type(screen.getByLabelText("Repeat new password"), "short");
  await user.click(screen.getByRole("button", { name: "Continue" }));
  expect(await screen.findByText("Use at least 8 characters.")).toBeTruthy();
  expect(core.forgotPrepare).not.toHaveBeenCalled();
});

test("keeping the Recovery Key makes the new credentials, confirms the kit and opens the vault", async () => {
  const user = await toForgot();
  await openWithCode(user);
  await newPassword(user);
  await user.click(screen.getByRole("radio", { name: /Keep the one I just used/ }));
  await user.click(screen.getByRole("button", { name: "Continue" }));
  await screen.findByText("Save your new Secret Key");
  expect(core.forgotPrepare).toHaveBeenCalledWith(PASSWORD, false);
  expect(screen.getByText(/revoke any device you do not trust/)).toBeTruthy();

  // The key is hidden until shown, and the vault only opens once the kit is confirmed.
  expect(screen.getByTestId("secret-key").textContent).not.toContain("ABCD");
  await user.click(screen.getByRole("button", { name: "Download Secret Key" }));
  expect(core.saveEmergencyKit).toHaveBeenCalled();
  core.checkKitKey.mockResolvedValueOnce(false);
  await user.type(screen.getByLabelText("Confirm you saved it"), "0000-0000");
  await user.click(screen.getByRole("button", { name: "Open my vault" }));
  expect(await screen.findByText(/do not match the end of your Secret Key/)).toBeTruthy();
  expect(core.forgotCommit).not.toHaveBeenCalled();

  const field = screen.getByLabelText("Confirm you saved it");
  await user.clear(field);
  await user.type(field, "89AB-4567");
  await user.click(screen.getByRole("button", { name: "Open my vault" }));
  await waitFor(() => expect(core.forgotCommit).toHaveBeenCalledWith(false));
});

test("a new Recovery Key is shown and confirmed before it is used", async () => {
  const user = await toForgot();
  await openWithCode(user);
  await newPassword(user);
  // The default is a new key, and Continue is not offered until it is made.
  expect(screen.queryByRole("button", { name: "Continue" })).toBeNull();
  await user.click(screen.getByRole("button", { name: "Make a Recovery Key" }));
  await user.click(await screen.findByRole("button", { name: "Make Recovery Key" }));
  await user.click(await screen.findByRole("button", { name: "I saved it, continue" }));
  await user.type(screen.getByLabelText("Last two groups"), "drwy-zt1f");
  await user.click(screen.getByRole("button", { name: "Confirm" }));
  expect(await screen.findByText("Your new Recovery Key is ready.")).toBeTruthy();
  await user.click(screen.getByRole("button", { name: "Continue" }));
  await screen.findByText("Save your new Secret Key");
  expect(core.forgotPrepare).toHaveBeenCalledWith(PASSWORD, true);
});

test("a key that does not open the vault is explained and the person can try again", async () => {
  core.forgotFind.mockRejectedValueOnce({
    code: "recovery_failed",
    message: "This Recovery Key does not open that vault.",
  });
  const user = await toForgot();
  await user.type(screen.getByLabelText("Recovery Key"), CODE);
  await user.click(screen.getByRole("button", { name: "Continue" }));
  expect(await screen.findByText("This Recovery Key does not open that vault.")).toBeTruthy();
  await user.click(screen.getByRole("button", { name: "Continue" }));
  await screen.findByText("Found your vault");
  expect(core.forgotFind).toHaveBeenCalledTimes(2);
});

test("going back drops the attempt", async () => {
  const user = await toForgot();
  await openWithCode(user);
  await user.click(screen.getByRole("button", { name: "Back" }));
  await waitFor(() => expect(core.forgotCancel).toHaveBeenCalled());
  expect(await screen.findByRole("heading", { name: "Open an existing vault" })).toBeTruthy();
});
