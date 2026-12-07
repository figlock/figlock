"""The site's theme switch (site/site.css) repeats the semantic colors of tokens.css, because tokens.css can only
follow the system theme and the site opens in light mode with a button for dark. This fails when they drift apart."""
import pathlib
import re
from html.parser import HTMLParser
import unittest

ROOT = pathlib.Path(__file__).resolve().parent.parent


def declarations(block: str) -> dict:
    return dict(re.findall(r"^\s*(--[\w-]+|color-scheme):\s*(.+?);", block, re.M))


def block_after(text: str, start: str) -> str:
    i = text.index(start)
    j = text.index("{", i)
    depth, k = 1, j + 1
    while depth:
        depth += {"{": 1, "}": -1}.get(text[k], 0)
        k += 1
    return text[j + 1 : k - 1]


class SwitchFinder(HTMLParser):
    """Collects aria-labels of checkbox switches inside label.theme-toggle inside header.site-header."""

    def __init__(self):
        super().__init__()
        self.stack = []
        self.switch_labels = []

    def handle_starttag(self, tag, attrs):
        a = dict(attrs)
        classes = (a.get("class") or "").split()
        if tag not in VOID:
            self.stack.append((tag, classes))
        if tag == "input" and a.get("type") == "checkbox" and a.get("role") == "switch" and (a.get("aria-label") or "").strip():
            in_header = any(t == "header" and "site-header" in c for t, c in self.stack)
            in_label = any(t == "label" and "theme-toggle" in c for t, c in self.stack)
            if in_header and in_label:
                self.switch_labels.append(a["aria-label"])

    def handle_endtag(self, tag):
        for i in range(len(self.stack) - 1, -1, -1):
            if self.stack[i][0] == tag:
                del self.stack[i:]
                break


VOID = {"area", "base", "br", "col", "embed", "hr", "img", "input", "link", "meta", "source", "track", "wbr"}


class SiteThemeMatchesTokens(unittest.TestCase):
    def setUp(self):
        self.tokens = (ROOT / "design" / "tokens.css").read_text()
        self.site = (ROOT / "site" / "site.css").read_text()

    def test_light_block_matches(self):
        want = declarations(block_after(self.tokens, ':root,\n:root[data-theme="light"]'))
        media = block_after(self.site, "@media (prefers-color-scheme: dark)")
        got = declarations(block_after(media, ':root:not([data-theme="dark"])'))
        self.assertEqual(want, got)

    def test_dark_block_matches(self):
        want = declarations(block_after(self.tokens, ':root[data-theme="dark"]'))
        got = declarations(block_after(self.site, ":root:has(.theme-toggle input:checked)"))
        self.assertEqual(want, got)

    def test_every_page_has_the_switch(self):
        pages = list((ROOT / "site").glob("**/index.html"))
        self.assertGreaterEqual(len(pages), 6)
        for page in pages:
            finder = SwitchFinder()
            finder.feed(page.read_text())
            self.assertTrue(finder.switch_labels, f"{page}: no switch in the site header")


if __name__ == "__main__":
    unittest.main()
