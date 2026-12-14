"""Static checks only; actual Android/Bluetooth behavior still needs devices."""
from pathlib import Path
import unittest
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
ANDROID = "{http://schemas.android.com/apk/res/android}"


class UlinkPlusManifestTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.manifest = ET.parse(ROOT / "ulink-plus" / "AndroidManifest.xml").getroot()
        cls.permissions = {p.get(ANDROID + "name"): p for p in cls.manifest.findall("uses-permission")}

    def test_separate_identity_and_legacy_floor(self):
        self.assertEqual(self.manifest.get("package"), "io.github.yeaminuli7.ulinkplus.preview")
        self.assertEqual(self.manifest.get(ANDROID + "versionCode"), "1")
        self.assertEqual(self.manifest.get(ANDROID + "versionName"), "0.3.0-experimental")
        sdk = self.manifest.find("uses-sdk")
        self.assertEqual(sdk.get(ANDROID + "minSdkVersion"), "23")
        self.assertEqual(sdk.get(ANDROID + "targetSdkVersion"), "35")
        app = self.manifest.find("application")
        self.assertEqual(app.get(ANDROID + "allowBackup"), "false")
        self.assertEqual(app.get(ANDROID + "usesCleartextTraffic"), "false")
        self.assertEqual(app.get(ANDROID + "supportsRtl"), "true")
        self.assertEqual(app.get(ANDROID + "label"), "Ulink+ Preview")
        activity = app.find("activity")
        self.assertEqual(activity.get(ANDROID + "exported"), "true")
        self.assertEqual(activity.get(ANDROID + "name"), "io.github.yeaminuli7.ulinkplus.MainActivity")

    def test_least_privilege_bluetooth_permissions(self):
        self.assertEqual(set(self.permissions), {
            "android.permission.BLUETOOTH", "android.permission.BLUETOOTH_ADMIN",
            "android.permission.ACCESS_FINE_LOCATION", "android.permission.BLUETOOTH_CONNECT",
            "android.permission.BLUETOOTH_SCAN", "android.permission.BLUETOOTH_ADVERTISE",
        })
        for name in ("BLUETOOTH", "BLUETOOTH_ADMIN", "ACCESS_FINE_LOCATION"):
            self.assertEqual(self.permissions["android.permission." + name].get(ANDROID + "maxSdkVersion"), "30")
        self.assertEqual(self.permissions["android.permission.BLUETOOTH_SCAN"].get(ANDROID + "usesPermissionFlags"),
                         "neverForLocation")
        self.assertNotIn("android.permission.INTERNET", self.permissions)
        self.assertNotIn("android.permission.BLUETOOTH_PRIVILEGED", self.permissions)
        self.assertNotIn("android.permission.RECORD_AUDIO", self.permissions)

    def test_no_services_receivers_or_native_libraries_in_project(self):
        app = self.manifest.find("application")
        self.assertEqual(app.findall("service"), [])
        self.assertEqual(app.findall("receiver"), [])
        self.assertEqual(list((ROOT / "ulink-plus").rglob("*.so")), [])

    def test_activity_scopes_permissions_and_foreground_work(self):
        source = (ROOT / "ulink-plus/src/io/github/yeaminuli7/ulinkplus/MainActivity.java").read_text()
        self.assertIn("action == ACTION_SCAN || action == ACTION_CONNECT || action == ACTION_PAIR", source)
        self.assertIn("addIfMissing(missing, Manifest.permission.BLUETOOTH_SCAN)", source)
        self.assertIn("if (action == ACTION_DISCOVERABLE) addIfMissing(missing, Manifest.permission.BLUETOOTH_ADVERTISE)", source)
        self.assertIn("finishWaitingForDiscovery", source)
        self.assertIn("if (Build.VERSION.SDK_INT >= 33) registerReceiver", source)
        self.assertIn("protected void onStop()", source)
        self.assertIn("stopEverything();", source)


if __name__ == "__main__":
    unittest.main()
