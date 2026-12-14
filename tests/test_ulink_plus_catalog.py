"""Static build/catalog checks; translations and layouts still need device review."""
from pathlib import Path
import json
import re
import sys
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "tools"))
import build_ulink_plus  # noqa: E402
import generate_ulink_catalog  # noqa: E402


class UlinkPlusCatalogTests(unittest.TestCase):
    def test_complete_and_up_to_date(self):
        catalog = json.loads(generate_ulink_catalog.SOURCE.read_text(encoding="utf-8"))
        self.assertEqual(next(iter(catalog)), "en")
        self.assertGreaterEqual(len(catalog), 10)
        self.assertEqual(set(catalog), set(generate_ulink_catalog.LABELS))
        generated = generate_ulink_catalog.render()  # validates every key and format placeholder
        self.assertEqual(generated, generate_ulink_catalog.OUTPUT.read_text(encoding="utf-8"))
        for code, entries in catalog.items():
            self.assertEqual(set(entries), set(catalog["en"]), code)
            if code != "en":
                self.assertNotEqual(entries["off"], catalog["en"]["off"], code)

    def test_literal_ui_keys_are_in_catalog(self):
        source_dir = ROOT / "ulink-plus/src/io/github/yeaminuli7/ulinkplus"
        source = (source_dir / "MainActivity.java").read_text(encoding="utf-8")
        source += (source_dir / "AppText.java").read_text(encoding="utf-8")
        catalog = json.loads(generate_ulink_catalog.SOURCE.read_text(encoding="utf-8"))["en"]
        keys = set(re.findall(r'\b(?:t|fmt|get|toastKey)\("([a-z][a-z0-9_]*)"', source))
        self.assertGreater(len(keys), 55)
        self.assertEqual(keys - set(catalog), set())

    def test_builder_never_overwrites_released_or_existing_files(self):
        for name in ("UlinkPlus-0.1.0-experimental.apk", "UlinkPlus-0.2.0-experimental.apk"):
            with self.assertRaises(ValueError):
                build_ulink_plus.validate_output(ROOT / "artifacts" / name)
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "existing.apk"
            path.write_bytes(b"keep")
            with self.assertRaises(ValueError):
                build_ulink_plus.validate_output(path)
            self.assertEqual(path.read_bytes(), b"keep")
            with self.assertRaises(ValueError):
                build_ulink_plus.validate_output(Path(directory) / "wrong.txt")
            self.assertEqual(build_ulink_plus.validate_output(Path(directory) / "new.apk"),
                             (Path(directory) / "new.apk").resolve())


if __name__ == "__main__":
    unittest.main()
