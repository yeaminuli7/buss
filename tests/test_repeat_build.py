import hashlib
import struct
import tempfile
import unittest
import warnings
import zlib
from pathlib import Path
from zipfile import ZIP_DEFLATED, ZIP_STORED, ZipFile

from tools.build_repeat_apk import (
    AUDIO_COMPAT_CLASS,
    DIAGNOSTIC_CLASS,
    HELPER_CLASS,
    INSTALL_FAILURE_CLASS,
    ORIGINAL_STARTUP_PERMISSIONS,
    STARTUP_PERMISSIONS,
    check_alignment,
    check_dex,
    compare_contents,
    create_aligned_archive,
    is_signature_file,
    patch_audio_compat_smali,
    patch_chat_smali,
    patch_diagnostic_app_smali,
    patch_diagnostic_launcher_smali,
    patch_startup_permissions,
)


SMALI = """.class public Lcom/transsion/intercom/view/activity/ChatActivity;
.method public final onCreate(Landroid/os/Bundle;)V
    .locals 2
    invoke-super {p0, p1}, Lx;->onCreate(Landroid/os/Bundle;)V
    return-void
.end method
.method public final onPause()V
    .locals 2
    invoke-super {p0}, Lx;->onPause()V
    return-void
.end method
.method public final onDestroy()V
    .locals 2
    invoke-super {p0}, Lx;->onDestroy()V
    return-void
.end method
"""


APP_SMALI = """.class public Lcom/transsion/intercom/App;
.method public final onCreate()V
    .locals 14

    const/4 v0, 0x1

    invoke-super {p0}, Landroid/app/Application;->onCreate()V

    const-string v1, "App"
    return-void
.end method
"""

LAUNCHER_SMALI = """.class public Lcom/transsion/intercom/view/activity/TranChatLauncherActivity;
.method public final onCreate(Landroid/os/Bundle;)V
    .locals 2

    invoke-super {p0, p1}, Landroid/app/Activity;->onCreate(Landroid/os/Bundle;)V

    const-string p1, "TranChatLauncherActivity"
    sget-boolean p1, LO2/u;->h:Z
    invoke-virtual {p0}, Landroid/app/Activity;->getIntent()Landroid/content/Intent;
    const-class v1, Lcom/transsion/intercom/view/activity/MainActivity;
    invoke-virtual {v0, p1}, Landroid/content/Intent;->putExtras(Landroid/content/Intent;)Landroid/content/Intent;
    const/high16 p1, 0x34000000
    invoke-virtual {p0}, Landroid/app/Activity;->finish()V
    return-void
.end method
"""


SERVICE_SMALI = """.class public Lcom/transsion/intercom/service/BtChatService;
.method public final onCreate()V
    .locals 6

    iget-object v0, p0, Lcom/transsion/intercom/service/BtChatService;->b:Lcom/transsion/hubsdk/aosp/media/TranAospAudioManager;

    if-eqz v0, :cond_9

    iget-object p0, p0, Lcom/transsion/intercom/service/BtChatService;->H:Lx2/m;

    const-string v1, "com.transsion.intercom"

    invoke-virtual {v0, v1, p0}, Lcom/transsion/hubsdk/aosp/media/TranAospAudioManager;->registerAudioModeChangeListeners(Ljava/lang/String;Lcom/transsion/hubsdk/api/media/TranAudioManager$ITranAudioModeChangeListener;)V

    :cond_9
    return-void
.end method
.method public final onDestroy()V
    .locals 8

    iget-object v2, p0, Lcom/transsion/intercom/service/BtChatService;->b:Lcom/transsion/hubsdk/aosp/media/TranAospAudioManager;

    if-eqz v2, :cond_c

    const-string v4, "com.transsion.intercom"

    invoke-virtual {v2, v4}, Lcom/transsion/hubsdk/aosp/media/TranAospAudioManager;->unregisterAudioModeChangeListeners(Ljava/lang/String;)V

    :cond_c
    return-void
.end method
"""


def sample_main_smali():
    constants = "".join(
        f'    const-string v{index}, "{permission}"\n\n'
        for index, permission in enumerate(ORIGINAL_STARTUP_PERMISSIONS)
    )
    return (
        ".method static constructor <clinit>()V\n    .locals 14\n\n"
        + constants
        + "    filled-new-array/range {v0 .. v13}, [Ljava/lang/String;\n\n"
        + "    move-result-object v0\n\n"
        + "    sput-object v0, Lcom/transsion/intercom/view/activity/MainActivity;->E:[Ljava/lang/String;\n\n"
        + "    return-void\n.end method\n"
        + ".method public final onCreate(Landroid/os/Bundle;)V\n    .locals 5\n\n"
        + "    :goto_0\n    const/16 v3, 0xe\n\n    if-ge v2, v3, :cond_1\n"
        + "    :cond_1\n    return-void\n.end method\n"
    )


class RepeatBuildTests(unittest.TestCase):
    def test_startup_permission_gate_removes_only_unrequestable_permissions(self):
        source = sample_main_smali()
        patched = patch_startup_permissions(source)
        self.assertEqual(len(STARTUP_PERMISSIONS), 12)
        self.assertNotIn("android.permission.BLUETOOTH_PRIVILEGED", patched)
        self.assertNotIn("android.permission.WRITE_SETTINGS", patched)
        for permission in STARTUP_PERMISSIONS:
            self.assertEqual(patched.count('"' + permission + '"'), 1)
        self.assertIn("filled-new-array/range {v0 .. v11}", patched)
        self.assertIn("array-length v3, v0", patched)
        self.assertNotIn("const/16 v3, 0xe", patched)
        with self.assertRaises(ValueError):
            patch_startup_permissions(patched)

    def test_startup_permission_gate_rejects_unexpected_input(self):
        source = sample_main_smali()
        with self.assertRaises(ValueError):
            patch_startup_permissions(source.replace("BLUETOOTH_PRIVILEGED", "UNKNOWN"))
        with self.assertRaises(ValueError):
            patch_startup_permissions(source.replace("const/16 v3, 0xe", "const/16 v3, 0xd"))
        with self.assertRaises(ValueError):
            patch_startup_permissions(source.replace("const-string v0,", "const-string v1,", 1))

    def test_audio_compat_catches_only_the_reported_error_and_preserves_cleanup(self):
        patched = patch_audio_compat_smali(SERVICE_SMALI)
        self.assertEqual(patched.count(AUDIO_COMPAT_CLASS), 1)
        self.assertIn(".catch Ljava/lang/NoSuchMethodError;", patched)
        self.assertNotIn(".catch Ljava/lang/Throwable;", patched)
        self.assertIn("->isReportedMissingConstructor(Ljava/lang/NoSuchMethodError;)Z", patched)
        self.assertIn("if-eqz v1, :rethrow_arena_audio_compat", patched)
        self.assertIn(":rethrow_arena_audio_compat\n    throw v0", patched)
        self.assertIn("iput-object v1, p0, Lcom/transsion/intercom/service/BtChatService;->b:", patched)
        self.assertIn("invoke-virtual {v0, v1, v2}", patched)
        self.assertEqual(patched.split(".method public final onDestroy()V", 1)[1],
                         SERVICE_SMALI.split(".method public final onDestroy()V", 1)[1])
        with self.assertRaises(ValueError):
            patch_audio_compat_smali(patched)
        with self.assertRaises(ValueError):
            patch_audio_compat_smali(SERVICE_SMALI.replace(".locals 6", ".locals 5"))
        with self.assertRaises(ValueError):
            patch_audio_compat_smali(SERVICE_SMALI.replace("unregisterAudioModeChangeListeners", "changedCleanup"))
        with self.assertRaises(ValueError):
            patch_audio_compat_smali(SERVICE_SMALI.replace("if-eqz v2, :cond_c", "if-nez v2, :cond_c"))
        with self.assertRaises(ValueError):
            patch_audio_compat_smali(SERVICE_SMALI.replace("iget-object p0, p0,", "iget-object v2, p0,"))

    def test_diagnostic_app_hook_is_guarded_and_has_a_safe_scratch_register(self):
        patched = patch_diagnostic_app_smali(APP_SMALI)
        self.assertEqual(patched.count(DIAGNOSTIC_CLASS), 1)
        self.assertIn("->install(Landroid/content/Context;)V", patched)
        self.assertIn(".catch Ljava/lang/Throwable;", patched)
        self.assertIn('move-exception v1\n\n    :after_arena_diagnostic_install\n    const-string v1, "App"', patched)
        with self.assertRaises(ValueError):
            patch_diagnostic_app_smali(patched)
        with self.assertRaises(ValueError):
            patch_diagnostic_app_smali(APP_SMALI.replace(".locals 14", ".locals 13"))
        with self.assertRaises(ValueError):
            patch_diagnostic_app_smali(APP_SMALI.replace('const-string v1, "App"', 'const-string v2, "App"'))

    def test_diagnostic_launcher_preserves_original_launch_body(self):
        patched = patch_diagnostic_launcher_smali(LAUNCHER_SMALI)
        self.assertEqual(patched.count(DIAGNOSTIC_CLASS), 1)
        self.assertIn("->showLauncher(Landroid/app/Activity;)Z", patched)
        self.assertIn(".catch Ljava/lang/Throwable;", patched)
        self.assertIn("goto :continue_arena_diagnostic_launcher", patched)
        continuation = patched.split(".method public final arenaContinueLaunch()V\n    .locals 3\n\n", 1)[1]
        original_tail = LAUNCHER_SMALI.split(
            "    invoke-super {p0, p1}, Landroid/app/Activity;->onCreate(Landroid/os/Bundle;)V\n\n", 1
        )[1]
        import re
        self.assertEqual(continuation, re.sub(r"\bp1\b", "v2", original_tail))
        with self.assertRaises(ValueError):
            patch_diagnostic_launcher_smali(patched)
        with self.assertRaises(ValueError):
            patch_diagnostic_launcher_smali(LAUNCHER_SMALI.replace(".locals 2", ".locals 3"))
        with self.assertRaises(ValueError):
            patch_diagnostic_launcher_smali(LAUNCHER_SMALI.replace("0x34000000", "0x04000000"))
        with self.assertRaises(ValueError):
            patch_diagnostic_launcher_smali(LAUNCHER_SMALI.replace('const-string p1, "TranChatLauncherActivity"',
                                                                  'const-string v0, "TranChatLauncherActivity"'))

    def test_dex_header_and_checksums(self):
        data = bytearray(112)
        data[:8] = b"dex\n035\x00"
        struct.pack_into("<I", data, 32, len(data))
        data[12:32] = hashlib.sha1(data[32:]).digest()
        struct.pack_into("<I", data, 8, zlib.adler32(data[12:]) & 0xFFFFFFFF)
        check_dex(bytes(data))
        data[-1] ^= 1
        with self.assertRaises(ValueError):
            check_dex(bytes(data))
        with self.assertRaises(ValueError):
            check_dex(b"not a dex")

    def test_patch_inserts_guarded_hooks_once(self):
        patched = patch_chat_smali(SMALI)
        self.assertEqual(patched.count(HELPER_CLASS), 3)
        self.assertIn("->install(Landroid/app/Activity;)V", patched)
        self.assertEqual(patched.count("->onPause(Landroid/app/Activity;)V"), 2)
        self.assertEqual(patched.count(".catch Ljava/lang/Throwable;"), 4)
        self.assertEqual(patched.count(INSTALL_FAILURE_CLASS), 1)
        self.assertIn("->showHookFailure(Landroid/app/Activity;Ljava/lang/Throwable;)V", patched)
        self.assertIn("{:try_repeat_install_report .. :end_repeat_install_report} :catch_repeat_install_report", patched)
        self.assertLess(patched.index("->install(Landroid/app/Activity;)V"), patched.index("    return-void"))
        with self.assertRaises(ValueError):
            patch_chat_smali(patched)

    def test_patch_rejects_missing_or_unexpected_method_shape(self):
        with self.assertRaises(ValueError):
            patch_chat_smali(SMALI.replace("onPause()V", "different()V"))
        with self.assertRaises(ValueError):
            patch_chat_smali(SMALI.replace(".locals 2", ".locals 0"))
        with self.assertRaises(ValueError):
            patch_chat_smali(SMALI.replace("    return-void\n.end method", "    return-void\n    return-void\n.end method", 1))

    def test_preserve_entries_and_align_stored_libraries(self):
        with tempfile.TemporaryDirectory() as directory:
            original, output = (Path(directory) / "original.apk", Path(directory) / "output.apk")
            with ZipFile(original, "w") as archive:
                archive.writestr("AndroidManifest.xml", b"manifest", compress_type=ZIP_DEFLATED)
                archive.writestr("classes.dex", b"original dex", compress_type=ZIP_STORED)
                archive.writestr("resources.arsc", b"resources", compress_type=ZIP_STORED)
                archive.writestr("lib/arm64-v8a/libnative.so", b"native contents", compress_type=ZIP_STORED)
                archive.writestr("META-INF/ANDROID.SF", b"old signature")
                archive.writestr("META-INF/androidx.example.version", b"metadata")
            with self.assertRaises(ValueError):
                check_alignment(original)
            create_aligned_archive(original, b"new dex", b"helper dex", output)
            check_alignment(output)
            compare_contents(original, output, b"new dex", b"helper dex")
            with ZipFile(output) as archive:
                self.assertNotIn("META-INF/ANDROID.SF", archive.namelist())
                self.assertEqual(archive.read("META-INF/androidx.example.version"), b"metadata")
                self.assertEqual(archive.read("classes.dex"), b"new dex")
                self.assertEqual(archive.read("classes2.dex"), b"helper dex")

    def test_rejects_duplicate_zip_entries(self):
        with tempfile.TemporaryDirectory() as directory:
            original, output = (Path(directory) / "original.apk", Path(directory) / "output.apk")
            with warnings.catch_warnings():
                warnings.simplefilter("ignore", UserWarning)
                with ZipFile(original, "w") as archive:
                    archive.writestr("classes.dex", b"one")
                    archive.writestr("classes.dex", b"two")
            with self.assertRaises(ValueError):
                create_aligned_archive(original, b"dex", b"helper", output)

    def test_signature_files_are_only_top_level_signatures(self):
        self.assertTrue(is_signature_file("META-INF/MANIFEST.MF"))
        self.assertTrue(is_signature_file("META-INF/android.rsa"))
        self.assertFalse(is_signature_file("META-INF/androidx.core.version"))
        self.assertFalse(is_signature_file("META-INF/services/example.SF"))


if __name__ == "__main__":
    unittest.main()
