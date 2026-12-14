import hashlib
import tempfile
import unittest
import xml.etree.ElementTree as ET
from pathlib import Path
from zipfile import BadZipFile, ZIP_STORED, ZipFile

from tools.apk_inventory import declared_components, sha256_file, zip_inventory


class ApkInventoryTests(unittest.TestCase):
    def test_sha256_is_computed_from_file_bytes(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "sample"
            path.write_bytes(b"abc")
            self.assertEqual(sha256_file(path), hashlib.sha256(b"abc").hexdigest())

    def test_zip_inventory_identifies_apk_entries(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "sample.apk.xml"
            with ZipFile(path, "w") as archive:
                archive.writestr("classes.dex", b"dex")
                archive.writestr("classes2.dex", b"dex2")
                archive.writestr("assets/table/test.sql", b"CREATE TABLE test (id INTEGER);")
                archive.writestr("lib/arm64-v8a/libexample.so", b"native")
                archive.writestr("lib/x86_64/libexample.so", b"native")
                archive.writestr("res/raw/not-a-dex.dex", b"resource")

            inventory = zip_inventory(path)
            self.assertIsNone(inventory["first_corrupt_entry"])
            self.assertEqual(inventory["entry_count"], 6)
            self.assertEqual(inventory["dex_files"], ["classes.dex", "classes2.dex"])
            self.assertEqual(inventory["native_abis"], ["arm64-v8a", "x86_64"])
            self.assertEqual(inventory["sql_assets"], ["assets/table/test.sql"])

    def test_zip_inventory_reports_corrupt_entry(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "bad.apk"
            with ZipFile(path, "w", compression=ZIP_STORED) as archive:
                archive.writestr("assets/payload.txt", b"unique payload bytes")
            data = path.read_bytes().replace(b"unique payload bytes", b"Unique payload bytes")
            path.write_bytes(data)
            self.assertEqual(zip_inventory(path)["first_corrupt_entry"], "assets/payload.txt")

    def test_non_zip_raises(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "not-an-apk"
            path.write_text("not a ZIP")
            with self.assertRaises(BadZipFile):
                zip_inventory(path)

    def test_components_preserve_absent_exported_attribute(self):
        manifest = ET.fromstring(
            '<manifest xmlns:android="http://schemas.android.com/apk/res/android">'
            '<application>'
            '<activity android:name="example.Main" android:exported="true" />'
            '<service android:name="example.Service" android:permission="example.PERMISSION" />'
            '</application></manifest>'
        )
        components = declared_components(manifest)
        self.assertEqual(components["activity"][0]["declared_exported"], "true")
        self.assertIsNone(components["service"][0]["declared_exported"])
        self.assertEqual(components["service"][0]["declared_permission"], "example.PERMISSION")
        self.assertEqual(components["receiver"], [])


if __name__ == "__main__":
    unittest.main()
