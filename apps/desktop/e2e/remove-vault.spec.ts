import { expect, test } from "@playwright/test";
import { GITHUB, calls, expectAccessible, openApp } from "./core";

const synced = { enabled: true, state: "idle", signedIn: true, lastSyncSecsAgo: 120 };
const PHRASE = "delete vault everywhere";

test.describe("remove this vault (FIG-310)", () => {
  test("offers removing from this Mac and deleting everywhere, worded apart", async ({ page }) => {
    await openApp(page, { items: [GITHUB], sync: synced });
    await page.getByRole("button", { name: "Settings" }).click();
    await page.getByTestId("settings-remove").click();
    await expect(page.getByRole("heading", { name: "Remove this vault" })).toBeVisible();
    await expect(page.getByText(/stays in your sync places/)).toBeVisible();
    await expect(page.getByText(/Permanently deletes the vault from this Mac/)).toBeVisible();
    await expectAccessible(page);
  });

  test("removing from this Mac asks first, then shows the welcome screen", async ({ page }) => {
    await openApp(page, { items: [GITHUB], sync: synced });
    await page.getByRole("button", { name: "Settings" }).click();
    await page.getByTestId("settings-remove").click();
    await page.getByRole("button", { name: "Remove from this Mac" }).click();
    const dialog = page.getByRole("dialog", { name: "Remove this vault from this Mac?" });
    await expectAccessible(page);
    await dialog.getByRole("button", { name: "Cancel" }).click();
    expect(await calls(page)).not.toContain("remove_vault_from_mac");

    await page.getByRole("button", { name: "Remove from this Mac" }).click();
    await dialog.getByRole("button", { name: "Remove from this Mac" }).click();
    await expect(page.getByRole("button", { name: "Create a new vault" })).toBeVisible();
    expect(await calls(page)).toContain("remove_vault_from_mac");
    expect(await calls(page)).not.toContain("delete_vault_everywhere");
  });

  test("deleting everywhere needs the typed phrase, then starts over", async ({ page }) => {
    await openApp(page, { items: [GITHUB], sync: synced });
    await page.getByRole("button", { name: "Settings" }).click();
    await page.getByTestId("settings-remove").click();
    await page.getByRole("button", { name: "Delete everywhere" }).click();
    const dialog = page.getByRole("dialog", { name: "Delete this vault everywhere?" });
    await expect(dialog).toContainText("Deleted from this Mac.");
    await expect(dialog).toContainText("signs out of Google");
    await expectAccessible(page);

    const confirm = dialog.getByRole("button", { name: "Delete everywhere" });
    await expect(confirm).toBeDisabled();
    await dialog.getByLabel(`Type "${PHRASE}" to confirm`).fill("delete vault");
    await expect(confirm).toBeDisabled();
    expect(await calls(page)).not.toContain("delete_vault_everywhere");

    await dialog.getByLabel(`Type "${PHRASE}" to confirm`).fill(PHRASE);
    await expect(confirm).toBeEnabled();
    await confirm.click();
    await expect(page.getByRole("button", { name: "Create a new vault" })).toBeVisible();
    expect(await calls(page)).toContain("delete_vault_everywhere");
  });

  test("a failed deletion says nothing was deleted and keeps the vault open", async ({ page }) => {
    await openApp(page, {
      items: [GITHUB],
      sync: synced,
      deleteEverywhereFails: ["drive_sign_in", "Sign in to Google first. Nothing was deleted."],
    });
    await page.getByRole("button", { name: "Settings" }).click();
    await page.getByTestId("settings-remove").click();
    await page.getByRole("button", { name: "Delete everywhere" }).click();
    const dialog = page.getByRole("dialog", { name: "Delete this vault everywhere?" });
    await dialog.getByLabel(`Type "${PHRASE}" to confirm`).fill(PHRASE);
    await dialog.getByRole("button", { name: "Delete everywhere" }).click();
    await expect(dialog.getByRole("alert")).toContainText("Nothing was deleted");
    await expect(dialog).toBeVisible();
  });
});
