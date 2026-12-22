import { describe, expect, it } from "vitest";
import { midSentence } from "./items";

describe("midSentence", () => {
  it("lowercases ordinary words and keeps acronyms", () => {
    expect(midSentence("Secure note")).toBe("secure note");
    expect(midSentence("SSH key")).toBe("SSH key");
    expect(midSentence("API token")).toBe("API token");
  });
});
