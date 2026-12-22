import { afterEach, expect, test, vi } from "vitest";

const setTheme = vi.fn(() => Promise.resolve());
vi.mock("@tauri-apps/api/window", () => ({ getCurrentWindow: () => ({ setTheme }) }));

import { applyAppearance, savedAppearance, setAppearance } from "./appearance";

afterEach(() => {
  localStorage.clear();
  document.documentElement.removeAttribute("data-theme");
});

test("starts on System, with no theme forced", () => {
  expect(savedAppearance()).toBe("system");
  applyAppearance(savedAppearance());
  expect(document.documentElement.hasAttribute("data-theme")).toBe(false);
});

test("Light and Dark set the theme and are remembered", () => {
  setAppearance("dark");
  expect(document.documentElement.getAttribute("data-theme")).toBe("dark");
  expect(savedAppearance()).toBe("dark");
  setAppearance("light");
  expect(document.documentElement.getAttribute("data-theme")).toBe("light");
  expect(savedAppearance()).toBe("light");
});

test("going back to System removes the forced theme", () => {
  setAppearance("dark");
  setAppearance("system");
  expect(document.documentElement.hasAttribute("data-theme")).toBe(false);
  expect(savedAppearance()).toBe("system");
});

test("an unknown saved value is ignored", () => {
  localStorage.setItem("figlock.appearance", "neon");
  expect(savedAppearance()).toBe("system");
});

test("the native window theme follows the choice, and System hands it back to the Mac", () => {
  Object.defineProperty(window, "__TAURI_INTERNALS__", { value: {}, configurable: true });
  try {
    setAppearance("dark");
    expect(setTheme).toHaveBeenLastCalledWith("dark");
    setAppearance("light");
    expect(setTheme).toHaveBeenLastCalledWith("light");
    setAppearance("system");
    expect(setTheme).toHaveBeenLastCalledWith(null);
  } finally {
    delete (window as unknown as Record<string, unknown>).__TAURI_INTERNALS__;
  }
});
