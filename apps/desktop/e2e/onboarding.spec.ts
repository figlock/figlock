import { expect, test, type Page } from "@playwright/test";
import { KEY, PASSWORD, calls, expectAccessible, openApp } from "./core";

// The Mac's first run, laid out like iPhone and Android (FIG-434): two choices, no folder or sync decisions,
// and Touch ID and AutoFill offered inside the vault.

const NEW_PASSWORD = "a long new passphrase 42";

async function pasteKey(page: Page) {
  await page.getByLabel("Secret Key group 1 of 8").click();
  await page.keyboard.insertText(KEY);
}

async function setupPrompt(page: Page) {
  const dialog = page.getByRole("dialog", { name: "Finish setting up this Mac" });
  await expect(dialog).toBeVisible();
  return dialog;
}

test.describe("first run", () => {
  test("welcome offers two choices only", async ({ page }) => {
    await openApp(page, { phase: "none" });
    await expect(page.getByRole("heading", { name: "Welcome to FigLock" })).toBeVisible();
    await expect(page.getByRole("button")).toHaveCount(2);
    await expect(page.getByRole("button", { name: "Create a new vault" })).toBeVisible();
    await expect(page.getByRole("button", { name: "Open an existing vault" })).toBeVisible();
  });

  test("create: password, Secret Key, check, Recovery Key, then Touch ID and AutoFill inside", async ({
    page,
  }) => {
    await openApp(page, { phase: "none", touchAvailable: true });
    await page.getByRole("button", { name: "Create a new vault" }).click();

    // 1. Password, with an eye on the first field only, and no folder or sync choice.
    await expect(page.getByText("Step 1 of 4")).toBeVisible();
    await expect(page.getByText("Saved on this Mac.")).toBeVisible();
    await expect(page.getByText(/Sync with/)).toHaveCount(0);
    await expect(page.getByText(/Touch ID/)).toHaveCount(0);
    const pw = page.getByLabel("Password", { exact: true });
    await pw.fill(NEW_PASSWORD);
    await page.getByRole("button", { name: "Show password" }).click();
    await expect(pw).toHaveAttribute("type", "text");
    await page.getByLabel("Confirm password").fill(NEW_PASSWORD);
    await expectAccessible(page);
    await page.getByRole("button", { name: "Continue" }).click();
    expect(await page.evaluate(() => (window as any).__core.lastCreate)).toEqual({
      path: "/Users/test/Library/Application Support/FigLock/vault",
    });

    // 2. Secret Key: hidden until shown, copied, and downloaded before going on.
    await expect(page.getByText("Step 2 of 4")).toBeVisible();
    await expect(page.getByTestId("secret-key")).not.toContainText("ABCD");
    await page.getByRole("button", { name: "Show", exact: true }).click();
    await expect(page.getByTestId("secret-key")).toContainText("ABCD");
    await page.getByRole("button", { name: "Copy", exact: true }).click();
    const next = page.getByRole("button", { name: "I saved it, continue" });
    await expect(next).toBeDisabled();
    await page.getByRole("button", { name: "Download Secret Key" }).click();
    await expectAccessible(page);
    await next.click();

    // 3. Check it by its last two groups.
    await expect(page.getByText("Step 3 of 4")).toBeVisible();
    await page.getByLabel("Last two groups of your Secret Key").fill("0000-0000");
    await page.getByRole("button", { name: "Continue" }).click();
    await expect(page.getByText(/do not match the end of your Secret Key/)).toBeVisible();
    await page.getByLabel("Last two groups of your Secret Key").fill("4567-89ab");
    await page.getByRole("button", { name: "Continue" }).click();

    // 4. Recovery Key: create it, download it, check it.
    await expect(page.getByText("Step 4 of 4")).toBeVisible();
    await expectAccessible(page);
    await page.getByRole("button", { name: "Create a Recovery Key" }).click();
    await expect(page.getByTestId("recovery-code")).toContainText("FLR1-");
    await page.getByRole("button", { name: "Download Recovery Key" }).click();
    await page.getByRole("button", { name: "I saved it, continue" }).click();
    await page.getByLabel("Last two groups").fill("ZTAF-1V86");
    await page.getByRole("button", { name: "Create vault" }).click();
    await expect(page.getByText(/do not match the end of the Recovery Key/)).toBeVisible();
    await page.getByLabel("Last two groups").fill("1v86-drwy");
    await page.getByRole("button", { name: "Create vault" }).click();

    // Inside the vault: Touch ID was not asked during setup, so it is offered now, then AutoFill.
    const dialog = await setupPrompt(page);
    expect(await page.evaluate(() => (window as any).__core.lastTouchId)).toBe(false);
    expect(await page.evaluate(() => (window as any).__core.recoveryMade)).toBe(true);
    await expectAccessible(page);
    const autofill = dialog.getByTestId("setup-autofill").getByRole("button", { name: "Turn on" });
    await expect(autofill).toBeDisabled();
    await dialog.getByTestId("setup-touch-id").getByRole("button", { name: "Turn on" }).click();
    await expect(dialog.getByTestId("setup-touch-id")).toContainText("On");
    await autofill.click();
    await expect(dialog.getByTestId("setup-autofill")).toContainText("On");
    expect(await calls(page)).toContain("open_autofill_settings");
    await dialog.getByRole("button", { name: "Done" }).click();
    await expect(dialog).toBeHidden();
    await expect(page.getByText("Your vault is empty")).toBeVisible();
  });

  test("create: skipping the Recovery Key goes straight in, and Not now closes the prompt", async ({
    page,
  }) => {
    await openApp(page, { phase: "none", touchAvailable: true });
    await page.getByRole("button", { name: "Create a new vault" }).click();
    await page.getByLabel("Password", { exact: true }).fill(NEW_PASSWORD);
    await page.getByLabel("Confirm password").fill(NEW_PASSWORD);
    await page.getByRole("button", { name: "Continue" }).click();
    await page.getByRole("button", { name: "Download Secret Key" }).click();
    await page.getByRole("button", { name: "I saved it, continue" }).click();
    await page.getByLabel("Last two groups of your Secret Key").fill("4567-89AB");
    await page.getByRole("button", { name: "Continue" }).click();
    await page.getByRole("button", { name: "Skip for now" }).click();
    const dialog = await setupPrompt(page);
    expect(await page.evaluate(() => (window as any).__core.recoveryMade)).toBe(false);
    await dialog.getByRole("button", { name: "Not now" }).click();
    await expect(dialog).toBeHidden();
    // A new vault does not sync until it is turned on in Settings.
    expect(await page.evaluate(() => (window as any).__core.sync.enabled)).toBe(false);
  });

  test("create: a vault already in FigLock's folder is offered instead", async ({ page }) => {
    await openApp(page, { phase: "none", vaultAtDefault: true });
    await page.getByRole("button", { name: "Create a new vault" }).click();
    await expect(page.getByText(/already a vault in FigLock's folder/)).toBeVisible();
    await expect(page.getByRole("button", { name: "Continue" })).toBeDisabled();
    await page.getByRole("button", { name: "Open that vault" }).click();
    await expect(page.getByText("Found a vault on this Mac")).toBeVisible();
  });

  test("create: another location can be chosen, and the default is used otherwise", async ({
    page,
  }) => {
    await openApp(page, { phase: "none", pickedFolder: "/Users/test/Dropbox/FigLock" });
    await page.getByRole("button", { name: "Create a new vault" }).click();
    await page.getByRole("button", { name: "Change location" }).click();
    await expect(page.getByTestId("location")).toContainText("Default:");
    await page.getByRole("button", { name: "Choose..." }).click();
    await page.getByRole("button", { name: "Done" }).click();
    await page.getByLabel("Password", { exact: true }).fill(NEW_PASSWORD);
    await page.getByLabel("Confirm password").fill(NEW_PASSWORD);
    await page.getByRole("button", { name: "Continue" }).click();
    await expect(page.getByText("Step 2 of 4")).toBeVisible();
    expect(await page.evaluate(() => (window as any).__core.lastCreate)).toEqual({
      path: "/Users/test/Dropbox/FigLock",
    });
  });
});

test.describe("open an existing vault", () => {
  test("the choice: pairing big, Drive and iCloud as tiles, a folder as a link", async ({
    page,
  }) => {
    await openApp(page, { phase: "none" });
    await page.getByRole("button", { name: "Open an existing vault" }).click();
    await expect(page.getByTestId("source-pair")).toBeVisible();
    await expect(page.getByTestId("source-drive")).toBeVisible();
    await expect(page.getByTestId("source-icloud")).toBeVisible();
    await expect(
      page.getByRole("button", { name: "Open from a folder on this Mac" }),
    ).toBeVisible();
    await expectAccessible(page);
  });

  test("Google Drive: sign in, Secret Key and password, and sync is on with no trip to Settings", async ({
    page,
  }) => {
    await openApp(page, { phase: "none", touchAvailable: true });
    await page.getByRole("button", { name: "Open an existing vault" }).click();
    await page.getByTestId("source-drive").click();
    await expectAccessible(page);
    await page.getByRole("button", { name: "Continue with Google" }).click();
    await expect(page.getByText("Found your vault in Google Drive")).toBeVisible();
    await expectAccessible(page);
    await pasteKey(page);
    await page.getByLabel("Password", { exact: true }).fill(PASSWORD);
    await page.getByRole("button", { name: "Open vault" }).click();
    await setupPrompt(page);
    expect(await page.evaluate(() => (window as any).__core.lastOpen)).toEqual({ drive: true });
    expect(await page.evaluate(() => (window as any).__core.sync.enabled)).toBe(true);
  });

  test("a wrong password says so and stays on the form", async ({ page }) => {
    await openApp(page, { phase: "none" });
    await page.getByRole("button", { name: "Open an existing vault" }).click();
    await page.getByTestId("source-icloud").click();
    await pasteKey(page);
    await page.getByLabel("Password", { exact: true }).fill("not it");
    await page.getByRole("button", { name: "Open vault" }).click();
    await expect(page.getByRole("alert")).toContainText("do not match this vault");
  });

  test("iCloud Drive not arrived yet is never a dead end", async ({ page }) => {
    await openApp(page, { phase: "none", icloudNotArrived: true, pickedFolder: "/Users/test/V" });
    await page.getByRole("button", { name: "Open an existing vault" }).click();
    await page.getByTestId("source-icloud").click();
    await expect(page.getByText(/has not arrived from iCloud Drive/)).toBeVisible();
    await expect(page.getByRole("button", { name: "Try again" })).toBeVisible();
    await page.getByRole("button", { name: "Choose a folder instead" }).click();
    await expect(page.getByText("Found a vault in that folder")).toBeVisible();
  });

  test("a folder: FigLock's folder is offered when it holds a vault", async ({ page }) => {
    await openApp(page, { phase: "none", vaultAtDefault: true });
    await page.getByRole("button", { name: "Open an existing vault" }).click();
    await page.getByRole("button", { name: "Open from a folder on this Mac" }).click();
    await expect(page.getByText("Found a vault on this Mac")).toBeVisible();
    expect(await calls(page)).not.toContain("choose_folder");
    await pasteKey(page);
    await page.getByLabel("Password", { exact: true }).fill(PASSWORD);
    await page.getByRole("button", { name: "Open vault" }).click();
    await expect(page.getByRole("button", { name: "Settings" })).toBeVisible();
    expect(await page.evaluate(() => (window as any).__core.lastOpen)).toEqual({
      path: "/Users/test/Library/Application Support/FigLock/vault",
    });
  });

  test("a folder: with nothing in FigLock's folder the picker opens at once", async ({ page }) => {
    await openApp(page, { phase: "none", pickedFolder: "/Users/test/Dropbox/FigLock" });
    await page.getByRole("button", { name: "Open an existing vault" }).click();
    await page.getByRole("button", { name: "Open from a folder on this Mac" }).click();
    await expect(page.getByText("Found a vault in that folder")).toBeVisible();
    await expect(page.getByText("/Users/test/Dropbox/FigLock")).toBeVisible();
  });

  test("Forgot your password? starts recovery from the place already chosen", async ({ page }) => {
    await openApp(page, { phase: "none", vaultAtDefault: true });
    await page.getByRole("button", { name: "Open an existing vault" }).click();
    await page.getByRole("button", { name: "Open from a folder on this Mac" }).click();
    await page.getByRole("button", { name: "Forgot your password?" }).click();
    await expect(page.getByRole("heading", { name: "I forgot my password" })).toBeVisible();
    await expect(page.getByRole("radiogroup")).toHaveCount(0);
    await expectAccessible(page);
  });
});

test.describe("join by pairing", () => {
  test("pick the place, enter the code and password, approve, and the Mac is in", async ({
    page,
  }) => {
    await openApp(page, { phase: "none", touchAvailable: true });
    await page.getByRole("button", { name: "Open an existing vault" }).click();
    await page.getByTestId("source-pair").click();
    await page.getByTestId("pair-drive").click();
    await page.getByRole("button", { name: "Continue with Google" }).click();
    await expect(page.getByRole("heading", { name: "Enter the invite code" })).toBeVisible();
    await page.getByLabel("Invite code").fill("ABCD-EFGH-JKMN-PQRS-TVWX");
    await page.getByLabel("Password", { exact: true }).fill(PASSWORD);
    await expectAccessible(page);
    await page.getByRole("button", { name: "Request to join" }).click();
    await expect(page.getByTestId("fingerprint")).toHaveText("K7M 2QX");
    // The other device approves; the password typed with the code opens the vault.
    await setupPrompt(page);
    expect(await page.evaluate(() => (window as any).__core.joining)).toEqual({ drive: true });
    expect(await page.evaluate(() => (window as any).__core.sync.enabled)).toBe(true);
  });

  test("a wrong password after approval is asked for again", async ({ page }) => {
    await openApp(page, { phase: "none" });
    await page.getByRole("button", { name: "Open an existing vault" }).click();
    await page.getByTestId("source-pair").click();
    await page.getByTestId("pair-icloud").click();
    await page.getByLabel("Invite code").fill("ABCD-EFGH-JKMN-PQRS-TVWX");
    await page.getByLabel("Password", { exact: true }).fill("not it");
    await page.getByRole("button", { name: "Request to join" }).click();
    await expect(page.getByRole("heading", { name: "This Mac is approved" })).toBeVisible();
    await expect(page.getByText("That password is not right. Try again.")).toBeVisible();
    await page.getByLabel("Password", { exact: true }).fill(PASSWORD);
    await page.getByRole("button", { name: "Open vault" }).click();
    await expect(page.getByRole("button", { name: "Settings" })).toBeVisible();
  });

  test("an incomplete code is explained by the code field", async ({ page }) => {
    await openApp(page, { phase: "none" });
    await page.getByRole("button", { name: "Open an existing vault" }).click();
    await page.getByTestId("source-pair").click();
    await page.getByTestId("pair-icloud").click();
    await page.getByLabel("Invite code").fill("ABCD");
    await page.getByLabel("Password", { exact: true }).fill(PASSWORD);
    await page.getByRole("button", { name: "Request to join" }).click();
    await expect(page.getByText(/That code is not complete/)).toBeVisible();
  });
});
