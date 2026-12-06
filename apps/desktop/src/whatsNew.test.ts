import { expect, test } from "vitest";

import { compareVersions, decide, notesFor, parseNotes } from "./whatsNew";

const file = `# FigLock 0.8.0

## New
- You can do a thing.

## Fixed
- The other thing no longer breaks.
`;

test("New bullets are kept and Fixed ones say so", () => {
  expect(parseNotes(file)).toEqual([
    "You can do a thing.",
    "Fixed: The other thing no longer breaks.",
  ]);
});

test("notes are found by version, and a version without a file has none", () => {
  const files = { "../../../release-notes/0.8.0.md": file };
  expect(notesFor("0.8.0", files)).toHaveLength(2);
  expect(notesFor("0.8.1", files)).toEqual([]);
  expect(notesFor("8.0", files)).toEqual([]);
});

test("versions compare by number, not text", () => {
  expect(compareVersions("0.10.0", "0.9.0")).toBeGreaterThan(0);
  expect(compareVersions("0.8.0", "0.8.0")).toBe(0);
  expect(compareVersions("0.7.0", "0.8.0-rc1")).toBeLessThan(0);
});

test("the card shows once, on the first launch after the version changes", () => {
  expect(decide("0.8.0", null, true)).toBe("record"); // first install: silent
  expect(decide("0.8.0", "0.7.0", true)).toBe("show"); // updated, has notes
  expect(decide("0.8.0", "0.7.0", false)).toBe("record"); // updated, no notes
  expect(decide("0.8.0", "0.8.0", true)).toBe("none"); // already seen
  expect(decide("0.7.0", "0.8.0", true)).toBe("record"); // downgrade
});
