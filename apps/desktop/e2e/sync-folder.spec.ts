import { expect, test } from "@playwright/test";
import { calls, expectAccessible, openApp } from "./core";

const refused = (page: import("@playwright/test").Page) =>
  page.evaluate(() => (window as any).__core.refusedFolders as string[]);

async function openSyncSettings(page: import("@playwright/test").Page, options = {}) {
  await openApp(page, options);
  await page.getByRole("button", { name: "Settings" }).click();
  await page.getByTestId("settings-sync").click();
  return page.getByTestId("folders-section");
}

test.describe("sync folders (FIG-301)", () => {
  test("the section is there with no folder, and explains itself", async ({ page }) => {
    const section = await openSyncSettings(page);
    await expect(section.getByRole("heading", { name: "Other sync folders" })).toBeVisible();
    await expect(section).toContainText("Dropbox, Syncthing or a network drive");
    await expect(section.getByRole("button", { name: "Add a sync folder" })).toBeEnabled();
    await expect(page.getByTestId("remote-row").filter({ hasText: "Sync now" })).toHaveCount(0);
    await expectAccessible(page);
  });

  test("a chosen folder is added as a row that syncs now and turns off", async ({ page }) => {
    const section = await openSyncSettings(page, { pickedFolder: "/Volumes/NAS/figlock-copy" });
    await section.getByRole("button", { name: "Add a sync folder" }).click();
    const row = section.getByTestId("remote-row");
    await expect(row).toContainText("figlock-copy");
    await expect(row).toContainText("/Volumes/NAS/figlock-copy");
    await expect(page.getByTestId("folder-status")).toHaveText("Synced just now");
    await expect(page.getByTestId("sync-badge")).toHaveText("Synced just now");
    expect(await calls(page)).toContain("sync_add_folder");
    await expect(section).not.toContainText("Keep an encrypted copy");
    await expectAccessible(page);

    await row.getByRole("button", { name: "Sync now" }).click();
    expect(await calls(page)).toContain("sync_now");

    await row.getByRole("button", { name: "Turn off" }).click();
    await expect(section.getByTestId("remote-row")).toHaveCount(0);
    await expect(section).toContainText("Keep an encrypted copy");
    await expect(page.getByTestId("sync-badge")).toHaveCount(0);
  });

  test("cancelling the folder dialog changes nothing", async ({ page }) => {
    const section = await openSyncSettings(page, { pickedFolder: null });
    await section.getByRole("button", { name: "Add a sync folder" }).click();
    expect(await calls(page)).not.toContain("sync_add_folder");
    await expect(section.getByRole("alert")).toHaveCount(0);
    await expect(section.getByTestId("remote-row")).toHaveCount(0);
  });

  test("the vault folder itself, and one inside it, are refused with words and nothing is added", async ({
    page,
  }) => {
    const local = "/Users/test/FigLock";
    const section = await openSyncSettings(page, { pickedFolder: `${local}/backup` });
    await section.getByRole("button", { name: "Add a sync folder" }).click();
    await expect(section.getByRole("alert")).toContainText("contain one another");
    await expect(section.getByTestId("remote-row")).toHaveCount(0);
    expect(await refused(page)).toEqual([`${local}/backup`]);
    // The message sits with the folders, not under Google Drive.
    await expect(page.getByRole("alert")).toHaveCount(1);
    await expectAccessible(page);
  });

  test("a folder that already holds other files is refused and no row appears", async ({
    page,
  }) => {
    const section = await openSyncSettings(page, { pickedFolder: "/Users/test/photos" });
    await section.getByRole("button", { name: "Add a sync folder" }).click();
    await expect(section.getByRole("alert")).toContainText("already holds other files");
    await expect(section.getByRole("alert")).toContainText("Nothing was changed");
    await expect(section.getByTestId("remote-row")).toHaveCount(0);
    await expect(page.getByTestId("sync-badge")).toHaveCount(0);
  });
});
