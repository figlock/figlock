# Release notes

One file per release, named after the version: `release-notes/0.8.0.md`. Write it in the PR that bumps the
version. `release.yml` refuses to build a tag without it (`scripts/check-release-notes.sh`).

What it feeds, from the same text:

- the GitHub release page,
- "What is new" in the update manifest (`latest.json`),
- the "FigLock is now <version>" card the Mac, iPhone and iPad apps show once, on the first launch after an
  update (the file is bundled into each app).

Format: plain bullets under `## New` and `## Fixed`, in the product voice. Second person, no jargon, no PR
titles, one line each, at most 6 bullets in total so the card stays short. Either heading may be left out.
Never use an em dash. This is separate from `CHANGELOG.md`, which stays generated.

```markdown
## New

- Password, Secret Key and Recovery Key are on one Settings screen on iPhone and iPad.

## Fixed

- Import warnings now show only after an import finishes.
```
