import { expect, test } from "@playwright/test";
import { calls, expectAccessible, openApp, type Options } from "./core";

const STRIPE = { id: "a1b2c3d4e5f60718", program: "deploy-bot", what: "Stripe key" };
const VAULT = {
  id: "0123456789abcdef",
  program: "claude",
  what: "Every item in the vault",
  scope: "vault" as const,
  secondsLeft: 540,
};
const AUDIT = [
  { event: "use.allowed", program: "deploy-bot", what: "Stripe key", item: "Stripe key" },
  { event: "grant.approved", program: "deploy-bot", what: "Stripe key", item: "Stripe key" },
  { event: "grant.denied", program: "claude", what: "Every item in the vault" },
  { event: "broker.start" },
];

async function openAgents(page: import("@playwright/test").Page, options: Options = {}) {
  await openApp(page, options);
  await page.getByRole("button", { name: "Agents" }).click();
}

test.describe("agents (FIG-289)", () => {
  test("lists what is approved, by title and program, and Revoke ends it at once", async ({
    page,
  }) => {
    await openAgents(page, { agents: { grants: [STRIPE, VAULT], audit: AUDIT } });
    const rows = page.getByTestId("grant-row");
    await expect(rows).toHaveCount(2);
    await expect(rows.first()).toContainText("deploy-bot");
    await expect(rows.first()).toContainText("Stripe key");
    await expect(rows.first()).toContainText("/opt/agent/bin/deploy-bot");
    await expect(rows.nth(1)).toContainText("9 min left");
    await expect(rows.first()).toContainText("until the broker is locked");
    // Nothing that looks like a token or a secret is on the page.
    await expect(page.locator("body")).not.toContainText(/sk_|token:|Bearer/);
    await expectAccessible(page);

    await rows
      .first()
      .getByRole("button", { name: /Revoke deploy-bot on Stripe key/ })
      .click();
    await expect(rows).toHaveCount(1);
    expect(await calls(page)).toContain("agent_revoke");
    // The audit view follows the change.
    await expect(page.getByTestId("audit-row").first()).toContainText("Approval ended");
  });

  test("with nothing approved it says so", async ({ page }) => {
    await openAgents(page, { agents: { grants: [] } });
    await expect(page.getByTestId("grants")).toContainText("No program is approved right now.");
    await expect(page.getByTestId("grant-row")).toHaveCount(0);
  });

  test("Lock broker asks first, ends every approval and says agents must wait for the next unlock", async ({
    page,
  }) => {
    await openAgents(page, { agents: { grants: [STRIPE, VAULT], audit: AUDIT } });
    await page.getByRole("button", { name: "Lock broker" }).click();
    const dialog = page.getByRole("alertdialog").or(page.getByRole("dialog"));
    await expect(dialog).toContainText("Every approval ends");
    await dialog.getByRole("button", { name: "Cancel" }).click();
    await expect(page.getByTestId("grant-row")).toHaveCount(2);

    await page.getByRole("button", { name: "Lock broker" }).click();
    await dialog.getByRole("button", { name: "Lock broker" }).click();
    await expect(page.getByTestId("grant-row")).toHaveCount(0);
    await expect(page.getByTestId("grants")).toContainText("The broker is locked");
    await expect(page.getByRole("button", { name: "Lock broker" })).toBeDisabled();
    expect(await calls(page)).toContain("agent_lock_broker");
  });

  test("the audit log is verified, newest first, and filters by item or program", async ({
    page,
  }) => {
    await openAgents(page, { agents: { audit: AUDIT } });
    await expect(page.getByTestId("audit-verified")).toContainText("4 records, none changed");
    const rows = page.getByTestId("audit-row");
    await expect(rows).toHaveCount(4);
    await expect(rows.first()).toContainText("Used a secret");
    await expect(rows.last()).toContainText("Broker started");

    const filter = page.getByLabel("Filter activity by item or program");
    await filter.fill("stripe");
    await expect(rows).toHaveCount(2);
    await filter.fill("claude");
    await expect(rows).toHaveCount(1);
    await expect(rows.first()).toContainText("Not approved");
    await filter.fill("nothing like this");
    await expect(page.getByTestId("audit")).toContainText("No activity matches.");
    await expectAccessible(page);
  });

  test("a log that fails verification is shown as broken and the rows stop before it", async ({
    page,
  }) => {
    await openAgents(page, { agents: { audit: AUDIT, auditBrokenAt: 3 } });
    const audit = page.getByTestId("audit");
    await expect(audit.getByRole("alert")).toContainText("failed verification at record 3");
    await expect(audit.getByRole("alert")).toContainText("cannot be trusted");
    await expect(page.getByTestId("audit-verified")).toHaveCount(0);
    await expect(page.getByTestId("audit-row")).toHaveCount(2);
  });

  test("a broker started in a terminal is called out, with nothing to revoke here", async ({
    page,
  }) => {
    await openAgents(page, { agents: { mode: "cli" } });
    await expect(page.getByTestId("grants")).toContainText("started in a terminal");
    await expect(page.getByRole("button", { name: "Lock broker" })).toBeDisabled();
  });
});
