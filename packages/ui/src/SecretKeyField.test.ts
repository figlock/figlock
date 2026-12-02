import { render, screen } from "@testing-library/svelte";
import userEvent from "@testing-library/user-event";
import { expect, test } from "vitest";

import SecretKeyField from "./SecretKeyField.svelte";

const box = (n: number) => screen.getByLabelText(`Secret Key group ${n} of 8`) as HTMLInputElement;

test("a group refuses symbols and U, reads I and O as 1 and 0, and upper-cases", async () => {
  const user = userEvent.setup();
  render(SecretKeyField, { value: "" });
  await user.click(box(1));
  await user.keyboard("a!b@u#i$o");
  expect(box(1).value).toBe("AB10");
});

test("a pasted key with dashes, spaces and junk spreads over the groups", async () => {
  const user = userEvent.setup();
  render(SecretKeyField, { value: "" });
  await user.click(box(1));
  await user.paste("fl1-abcd efgh-jkmn!-pqrs-tvwx-yz01-2345-6789");
  const groups = Array.from({ length: 8 }, (_, i) => box(i + 1).value);
  expect(groups).toEqual(["ABCD", "EFGH", "JKMN", "PQRS", "TVWX", "YZ01", "2345", "6789"]);
});
