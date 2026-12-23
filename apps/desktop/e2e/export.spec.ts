import { expect, test } from "@playwright/test";
import { GITHUB, NOTE, PASSWORD, STRIPE, calls, expectAccessible, openApp } from "./core";

const exported = (page: import("@playwright/test").Page) =>
  page.evaluate(
    () => (window as any).__core.exports as { includeSecrets: boolean; itemIds: string[] | null }[],
  );

async function openExport(page: import("@playwright/test").Page) {
  await page.getByRole("button", { name: "Settings" }).click();
  await page.getByTestId("settings-export").click();
  await expect(page.getByRole("heading", { name: "Export" })).toBeVisible();
}

/** Step one of the flow: choose every item, then Continue to the options. */
async function chooseAll(page: import("@playwright/test").Page) {
  await page.getByRole("button", { name: "Select All", exact: true }).click();
  await page.getByRole("button", { name: "Continue" }).click();
}

test.describe("export (FIG-287)", () => {
  test("without secrets nothing is asked", async ({ page }) => {
    await openApp(page, { items: [GITHUB] });
    await openExport(page);
    await expectAccessible(page);
    await chooseAll(page);
    await expectAccessible(page);
    await page.getByRole("button", { name: "Export..." }).click();
    await expect(page.getByTestId("export-saved")).toBeVisible();
    expect(await exported(page)).toEqual([
      {
        includeSecrets: false,
        includeDeleted: false,
        itemIds: [expect.any(String)],
        password: null,
      },
    ]);
  });

  test("with secrets and no Touch ID the password is typed, and a wrong one writes nothing", async ({
    page,
  }) => {
    await openApp(page, { items: [GITHUB] });
    await openExport(page);
    await chooseAll(page);
    await page.getByTestId("include-secrets").check();
    await page.getByRole("button", { name: "Export..." }).click();
    const dialog = page.getByRole("dialog", { name: "Export with secrets" });
    await expectAccessible(page);
    await dialog.getByLabel("Password", { exact: true }).fill("not it at all");
    await dialog.getByRole("button", { name: "Export", exact: true }).click();
    await expect(dialog.getByRole("alert")).toContainText("do not match");
    expect(await exported(page)).toEqual([]);

    await dialog.getByLabel("Password", { exact: true }).fill(PASSWORD);
    await dialog.getByRole("button", { name: "Export", exact: true }).click();
    await expect(page.getByTestId("export-saved")).toBeVisible();
    expect((await exported(page))[0].includeSecrets).toBe(true);
  });

  test("with Touch ID on, it is asked instead of the password, and declining writes nothing", async ({
    page,
  }) => {
    await openApp(page, {
      items: [GITHUB],
      route: "settings",
      touchAvailable: true,
      quickUnlock: true,
      touchDeclined: true,
    });
    await openExport(page);
    await chooseAll(page);
    await page.getByTestId("include-secrets").check();
    await page.getByRole("button", { name: "Export..." }).click();
    await expect(page.getByRole("alert").last()).toContainText("Touch ID was not confirmed");
    expect(await exported(page)).toEqual([]);
    expect(await calls(page)).toContain("export_vault");
  });

  test("only the chosen items are sent, and Continue waits for a choice (FIG-332)", async ({
    page,
  }) => {
    await openApp(page, { items: [GITHUB, STRIPE, NOTE] });
    await openExport(page);
    const next = page.getByRole("button", { name: "Continue" });
    await expect(next).toBeDisabled();
    await expect(page.getByTestId("export-count")).toHaveText("0 items selected");

    await page.getByRole("checkbox", { name: /^GitHub/ }).check();
    await expect(page.getByTestId("export-count")).toHaveText("1 item selected");
    // A selection survives a search that hides it.
    await page.getByLabel("Search items to export").fill("stripe");
    await expect(page.getByRole("checkbox", { name: /^GitHub/ })).toHaveCount(0);
    await expect(page.getByTestId("export-count")).toHaveText("1 item selected");
    await page.getByRole("button", { name: "Select All", exact: true }).click();
    await expect(page.getByTestId("export-count")).toHaveText("2 items selected");
    await page.getByRole("button", { name: "Deselect All", exact: true }).click();
    await expect(page.getByTestId("export-count")).toHaveText("1 item selected");

    await page.getByLabel("Search items to export").fill("");
    await next.click();
    await page.getByRole("button", { name: "Export..." }).click();
    await expect(page.getByTestId("export-saved")).toBeVisible();
    expect((await exported(page))[0].itemIds).toHaveLength(1);
  });

  test("Export everything skips the choice", async ({ page }) => {
    await openApp(page, { items: [GITHUB, STRIPE] });
    await openExport(page);
    await page.getByRole("button", { name: "Export everything" }).click();
    await page.getByRole("button", { name: "Export..." }).click();
    await expect(page.getByTestId("export-saved")).toBeVisible();
    expect((await exported(page))[0].itemIds).toBeNull();
  });

  test("cancelling the save dialog says nothing was saved", async ({ page }) => {
    await openApp(page, { items: [GITHUB], kitDialogCancelled: true });
    await openExport(page);
    await chooseAll(page);
    await page.getByRole("button", { name: "Export..." }).click();
    await expect(page.getByTestId("export-saved")).toHaveCount(0);
  });
});
