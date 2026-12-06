import { render, screen } from "@testing-library/svelte";
import userEvent from "@testing-library/user-event";
import { beforeEach, expect, test } from "vitest";

import WhatsNewBanner from "./WhatsNewBanner.svelte";
import { lastSeenVersion } from "./whatsNew";

const notes = ["You can do a thing.", "Fixed: It no longer breaks."];

beforeEach(() => localStorage.clear());

test("after an update the card lists the notes, and Got it remembers the version for good", async () => {
  render(WhatsNewBanner, { version: "0.8.0", notes, lastSeen: "0.7.0" });
  expect(await screen.findByText("FigLock is now 0.8.0")).toBeTruthy();
  expect(screen.getByText("Fixed: It no longer breaks.")).toBeTruthy();
  expect(lastSeenVersion()).toBeNull(); // not remembered until dismissed

  await userEvent.click(screen.getByRole("button", { name: "Got it" }));
  expect(screen.queryByText("FigLock is now 0.8.0")).toBeNull();
  expect(lastSeenVersion()).toBe("0.8.0");
});

test("a first install shows nothing and records the version", async () => {
  render(WhatsNewBanner, { version: "0.8.0", notes, lastSeen: null });
  await Promise.resolve();
  expect(screen.queryByText("FigLock is now 0.8.0")).toBeNull();
  expect(lastSeenVersion()).toBe("0.8.0");
});

test("an update with no notes shows nothing and records the version", async () => {
  render(WhatsNewBanner, { version: "0.8.0", notes: [], lastSeen: "0.7.0" });
  await Promise.resolve();
  expect(screen.queryByText("FigLock is now 0.8.0")).toBeNull();
  expect(lastSeenVersion()).toBe("0.8.0");
});

test("the same version again shows nothing", async () => {
  render(WhatsNewBanner, { version: "0.8.0", notes, lastSeen: "0.8.0" });
  await Promise.resolve();
  expect(screen.queryByText("FigLock is now 0.8.0")).toBeNull();
});
