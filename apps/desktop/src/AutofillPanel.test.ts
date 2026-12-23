import { render, screen, waitFor } from "@testing-library/svelte";
import userEvent from "@testing-library/user-event";
import { beforeEach, expect, test, vi } from "vitest";

const core = vi.hoisted(() => ({
  vaultState: vi.fn(),
  turnAutofillOn: vi.fn(),
  turnAutofillOff: vi.fn(),
  openAutofillSettings: vi.fn(),
}));

vi.mock("./vault", () => ({
  vaultState: core.vaultState,
  turnAutofillOn: core.turnAutofillOn,
  turnAutofillOff: core.turnAutofillOff,
  openAutofillSettings: core.openAutofillSettings,
}));
vi.mock("./workspace", () => ({
  getWorkspace: () => ({}),
  failure: (_w: unknown, e: { message: string }) => e.message,
}));

import AutofillPanel from "./AutofillPanel.svelte";

const base = {
  phase: "unlocked",
  touchAvailable: true,
  autofill: { available: true, on: false, published: false },
};
const on = { ...base, autofill: { available: true, on: true, published: true } };

beforeEach(() => vi.clearAllMocks());

test("nothing shows on a Mac without Touch ID", async () => {
  core.vaultState.mockResolvedValue({ ...base, touchAvailable: false });
  render(AutofillPanel);
  await waitFor(() => expect(core.vaultState).toHaveBeenCalled());
  expect(screen.queryByText("AutoFill in Safari and other apps")).toBeNull();
});

test("without Touch ID turned on the switch is off and says why", async () => {
  core.vaultState.mockResolvedValue({
    ...base,
    autofill: { available: false, on: false, published: false },
  });
  render(AutofillPanel);
  expect(await screen.findByText(/Turn on Touch ID first/)).toBeTruthy();
  expect(
    (screen.getByRole("button", { name: "Turn on AutoFill" }) as HTMLButtonElement).disabled,
  ).toBe(true);
});

test("turning it on sends the command and shows On with the way to System Settings", async () => {
  const user = userEvent.setup();
  core.vaultState.mockResolvedValue(base);
  core.turnAutofillOn.mockResolvedValue(on);
  render(AutofillPanel);
  await user.click(await screen.findByRole("button", { name: "Turn on AutoFill" }));
  expect(core.turnAutofillOn).toHaveBeenCalledTimes(1);
  expect(await screen.findByRole("button", { name: "Turn off AutoFill" })).toBeTruthy();
  await user.click(screen.getByRole("button", { name: "Open System Settings" }));
  expect(core.openAutofillSettings).toHaveBeenCalledTimes(1);
});

test("a locked vault cannot turn it on", async () => {
  core.vaultState.mockResolvedValue({ ...base, phase: "locked" });
  render(AutofillPanel);
  const button = await screen.findByRole("button", { name: "Turn on AutoFill" });
  expect((button as HTMLButtonElement).disabled).toBe(true);
});

test("a refusal is shown and the switch stays off", async () => {
  const user = userEvent.setup();
  core.vaultState.mockResolvedValue(base);
  core.turnAutofillOn.mockRejectedValue({
    message: "this build of FigLock is not signed for AutoFill",
  });
  render(AutofillPanel);
  await user.click(await screen.findByRole("button", { name: "Turn on AutoFill" }));
  expect(await screen.findByText(/not signed for AutoFill/)).toBeTruthy();
  expect(screen.getByRole("button", { name: "Turn on AutoFill" })).toBeTruthy();
});

test("turning it off sends the command", async () => {
  const user = userEvent.setup();
  core.vaultState.mockResolvedValue(on);
  core.turnAutofillOff.mockResolvedValue(base);
  render(AutofillPanel);
  await user.click(await screen.findByRole("button", { name: "Turn off AutoFill" }));
  expect(core.turnAutofillOff).toHaveBeenCalledTimes(1);
  expect(await screen.findByRole("button", { name: "Turn on AutoFill" })).toBeTruthy();
});
