"""Behaviour tests for design/gen-kotlin-theme.py: run as CI does, on the real tokens and on edited copies.
Run: python3 -I -m unittest discover -s design
"""
import pathlib
import re
import subprocess
import sys
import tempfile
import unittest

DESIGN = pathlib.Path(__file__).resolve().parent
SCRIPT = DESIGN / "gen-kotlin-theme.py"
TOKENS = DESIGN / "tokens.css"
COMMITTED = DESIGN.parent / "apps/android/app/src/main/kotlin/com/figlock/android/theme/Tokens.generated.kt"


def run(*args: str) -> subprocess.CompletedProcess:
    return subprocess.run([sys.executable, "-I", str(SCRIPT), *args], capture_output=True, text=True)


class Generator(unittest.TestCase):
    def setUp(self):
        self._tmp = tempfile.TemporaryDirectory()
        self.dir = pathlib.Path(self._tmp.name)
        self.addCleanup(self._tmp.cleanup)

    def generate(self, css: str) -> subprocess.CompletedProcess:
        (self.dir / "tokens.css").write_text(css)
        return run("--tokens", str(self.dir / "tokens.css"), "--out", str(self.dir / "out.kt"))

    def kotlin(self) -> str:
        return (self.dir / "out.kt").read_text()

    def test_the_committed_theme_is_what_the_tokens_produce(self):
        done = run("--check")
        self.assertEqual(done.returncode, 0, done.stderr)
        self.assertTrue(COMMITTED.exists())

    def test_it_emits_every_light_and_dark_color(self):
        self.assertEqual(self.generate(TOKENS.read_text()).returncode, 0)
        out = self.kotlin()
        self.assertIn("primary = Color(0xFF3B5AFE),", out)  # light --color-primary
        self.assertIn("primary = Color(0xFF9FB0FF),", out)  # dark --color-primary
        self.assertIn("overlay = Color(0x801B191D),", out)  # alpha is the first byte
        self.assertEqual(len(re.findall(r"^        primary = ", out, re.M)), 2)
        self.assertEqual(len(re.findall(r" = Color\(0x", out)), 48)  # 24 colors x light and dark

    def test_it_converts_units_and_keeps_the_android_touch_target(self):
        self.assertEqual(self.generate(TOKENS.read_text()).returncode, 0)
        out = self.kotlin()
        self.assertIn("val s4 = 16.dp\n", out)
        self.assertIn("val touchTarget = 48.dp\n", out)
        self.assertIn("val base: Int = 200", out.replace("const ", ""))
        self.assertIn("val standard = CubicBezierEasing(0.2f, 0f, 0f, 1f)\n", out)

    def test_a_changed_token_changes_the_output_and_fails_the_check(self):
        tokens, out = self.dir / "tokens.css", self.dir / "out.kt"
        tokens.write_text(TOKENS.read_text())
        self.assertEqual(run("--tokens", str(tokens), "--out", str(out)).returncode, 0)
        tokens.write_text(TOKENS.read_text().replace("--color-primary: #3b5afe;", "--color-primary: #112233;"))
        done = run("--check", "--tokens", str(tokens), "--out", str(out))
        self.assertEqual(done.returncode, 1)
        self.assertIn("out of date", done.stderr)

    def test_a_missing_token_is_an_error_not_a_silent_gap(self):
        done = self.generate(TOKENS.read_text().replace("--color-agent:", "--color-agentx:", 1))
        self.assertEqual(done.returncode, 2)
        self.assertIn("--color-agent", done.stderr)


if __name__ == "__main__":
    unittest.main()
