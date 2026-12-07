"""The site's theme switch (site/site.css) repeats the semantic colors of tokens.css, because tokens.css can only
follow the system theme and the site opens in light mode with a button for dark. This fails when they drift apart."""
import pathlib
import re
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
            self.assertIn('class="theme-toggle"', page.read_text(), page)


if __name__ == "__main__":
    unittest.main()
