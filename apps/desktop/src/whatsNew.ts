/**
 * The "FigLock is now <version>" card (FIG-348). It shows once, on the first launch after the version changes,
 * and only when that version has release notes. The notes are release-notes/<version>.md, bundled into the app
 * at build time so the card works offline.
 */

const bundled = import.meta.glob("../../../release-notes/[0-9]*.md", {
  query: "?raw",
  import: "default",
  eager: true,
}) as Record<string, string>;

const KEY = "figlock.lastSeenVersion";

/** The bullets of a release-notes file: "New" ones as written, "Fixed" ones start with "Fixed: ". */
export function parseNotes(markdown: string): string[] {
  const out: string[] = [];
  let section: "New" | "Fixed" | null = null;
  for (const raw of markdown.split(/\r?\n/)) {
    const line = raw.replace(/\s+$/, "");
    const heading = /^## (New|Fixed)\s*$/.exec(line);
    if (heading) {
      section = heading[1] as "New" | "Fixed";
    } else if (section && line.startsWith("- ")) {
      const text = line.slice(2).trim();
      if (text) out.push(section === "Fixed" ? `Fixed: ${text}` : text);
    }
  }
  return out;
}

/** The bullets for `version`, or an empty list when there are no notes for it. */
export function notesFor(version: string, files: Record<string, string> = bundled): string[] {
  const hit = Object.entries(files).find(([path]) => path.endsWith(`/${version}.md`));
  return hit ? parseNotes(hit[1]) : [];
}

const parts = (v: string) =>
  v
    .split("-")[0]
    .split(".")
    .map((n) => Number.parseInt(n, 10) || 0);

/** Negative when `a` is older than `b`. A pre-release suffix is ignored. */
export function compareVersions(a: string, b: string): number {
  const x = parts(a);
  const y = parts(b);
  for (let i = 0; i < Math.max(x.length, y.length); i++) {
    const d = (x[i] ?? 0) - (y[i] ?? 0);
    if (d !== 0) return d;
  }
  return 0;
}

/**
 * What to do at launch. `show`: the card, then remember on dismiss. `record`: remember silently (first
 * install, a version with no notes, or a downgrade). `none`: this version was already seen.
 */
export function decide(
  running: string,
  lastSeen: string | null,
  hasNotes: boolean,
): "show" | "record" | "none" {
  if (lastSeen === null) return "record";
  const order = compareVersions(running, lastSeen);
  if (order === 0) return "none";
  if (order < 0) return "record";
  return hasNotes ? "show" : "record";
}

export function lastSeenVersion(): string | null {
  try {
    return localStorage.getItem(KEY);
  } catch {
    return null;
  }
}

export function rememberVersion(version: string) {
  try {
    localStorage.setItem(KEY, version);
  } catch {
    // Storage can be unavailable; the card may then show again next launch, which is harmless.
  }
}
