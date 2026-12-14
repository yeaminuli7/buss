#!/usr/bin/env python3
"""Build an unofficial repeat-button patch for one specific UltraLink APK.

The supplied APK is never modified. Android resources and non-signature ZIP
entries are copied from the original, with only classes.dex replaced and
classes2.dex added. A caller-supplied certificate and PKCS#8 key sign the result.
This is a build aid, not a substitute for real-device testing.
"""
from __future__ import annotations

import argparse
import copy
import hashlib
import os
import re
import shutil
import struct
import subprocess
import tempfile
import zlib
from pathlib import Path
from zipfile import ZIP_STORED, ZipFile, ZipInfo

ROOT = Path(__file__).resolve().parents[1]
EXPECTED_INPUT_SHA256 = "15c78a6e0df61d89f0c3b5ab8f5953f2182128dce6c38cdbe19ba3a6f3b153fd"
CHAT_SMALI = "smali/com/transsion/intercom/view/activity/ChatActivity.smali"
MAIN_SMALI = "smali/com/transsion/intercom/view/activity/MainActivity.smali"
SERVICE_SMALI = "smali/com/transsion/intercom/service/BtChatService.smali"
APP_SMALI = "smali/com/transsion/intercom/App.smali"
LAUNCHER_SMALI = "smali/com/transsion/intercom/view/activity/TranChatLauncherActivity.smali"
HELPER_CLASS = "Lcom/arena/ultralink/repeat/RepeatPatch;"
INSTALL_FAILURE_CLASS = "Lcom/arena/ultralink/repeat/RepeatInstallFailure;"
DIAGNOSTIC_CLASS = "Lcom/arena/ultralink/diagnostic/CrashDiagnostic;"
AUDIO_COMPAT_CLASS = "Lcom/arena/ultralink/compat/AudioModeCompatibility;"
LAUNCHER_CLASS = "Lcom/transsion/intercom/view/activity/TranChatLauncherActivity;"

# The original MainActivity blocks startup if either a signature/privileged
# permission or a special-access permission is denied by requestPermissions().
# Neither can be granted by a normal runtime permission prompt. Keep the
# service's 12 actual permission checks, and keep both declarations in the
# untouched manifest; this does not grant the two omitted permissions.
ORIGINAL_STARTUP_PERMISSIONS = (
    "android.permission.BLUETOOTH",
    "android.permission.RECORD_AUDIO",
    "android.permission.BLUETOOTH_SCAN",
    "android.permission.BLUETOOTH_ADVERTISE",
    "android.permission.BLUETOOTH_CONNECT",
    "android.permission.BLUETOOTH_PRIVILEGED",
    "android.permission.ACCESS_FINE_LOCATION",
    "android.permission.ACCESS_COARSE_LOCATION",
    "android.permission.POST_NOTIFICATIONS",
    "android.permission.ACCESS_WIFI_STATE",
    "android.permission.WRITE_SETTINGS",
    "android.permission.READ_PHONE_STATE",
    "android.permission.READ_PHONE_NUMBERS",
    "android.permission.READ_CONTACTS",
)
NON_RUNTIME_STARTUP_PERMISSIONS = frozenset({
    "android.permission.BLUETOOTH_PRIVILEGED",
    "android.permission.WRITE_SETTINGS",
})
STARTUP_PERMISSIONS = tuple(
    permission for permission in ORIGINAL_STARTUP_PERMISSIONS
    if permission not in NON_RUNTIME_STARTUP_PERMISSIONS
)


def sha256_file(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as source:
        for chunk in iter(lambda: source.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def check_dex(data: bytes) -> None:
    """Check DEX header size, declared length, SHA-1, and Adler-32."""
    if len(data) < 112 or not re.fullmatch(rb"dex\n0\d\d\x00", data[:8]):
        raise ValueError("Invalid DEX header")
    if struct.unpack_from("<I", data, 32)[0] != len(data):
        raise ValueError("DEX length does not match its header")
    if hashlib.sha1(data[32:]).digest() != data[12:32]:
        raise ValueError("DEX SHA-1 does not match its header")
    if zlib.adler32(data[12:]) & 0xFFFFFFFF != struct.unpack_from("<I", data, 8)[0]:
        raise ValueError("DEX Adler-32 does not match its header")


def _hook(label: str, method: str) -> str:
    failure_report = ""
    if label == "install":
        # The helper itself may fail to load before its own try/catch runs.
        # Report that separately, but guard the reporter too so chat still opens.
        failure_report = (
            "    :try_repeat_install_report\n"
            f"    invoke-static {{p0, v0}}, {INSTALL_FAILURE_CLASS}->showHookFailure(Landroid/app/Activity;Ljava/lang/Throwable;)V\n"
            "    :end_repeat_install_report\n"
            "    .catch Ljava/lang/Throwable; {:try_repeat_install_report .. :end_repeat_install_report} :catch_repeat_install_report\n"
            "    goto :after_repeat_install\n\n"
            "    :catch_repeat_install_report\n"
            "    move-exception v0\n\n"
        )
    return (
        f"    :try_repeat_{label}\n"
        f"    invoke-static {{p0}}, {HELPER_CLASS}->{method}(Landroid/app/Activity;)V\n"
        f"    :end_repeat_{label}\n"
        f"    .catch Ljava/lang/Throwable; {{:try_repeat_{label} .. :end_repeat_{label}}} :catch_repeat_{label}\n"
        f"    goto :after_repeat_{label}\n\n"
        f"    :catch_repeat_{label}\n"
        f"    move-exception v0\n\n"
        f"{failure_report}"
        f"    :after_repeat_{label}\n"
    )


def patch_chat_smali(source: str) -> str:
    """Hook the known activity once, rejecting unexpected or already patched code."""
    if HELPER_CLASS in source or INSTALL_FAILURE_CLASS in source:
        raise ValueError("ChatActivity appears to be already patched")
    specs = [
        ("onCreate(Landroid/os/Bundle;)V", "install", "install", "return"),
        ("onPause()V", "pause", "onPause", "start"),
        ("onDestroy()V", "destroy", "onPause", "start"),
    ]
    for signature, label, helper_method, position in specs:
        declaration = ".method public final " + signature + "\n"
        if source.count(declaration) != 1:
            raise ValueError(f"Expected exactly one {signature} declaration")
        begin = source.index(declaration)
        end = source.find(".end method", begin)
        if end < 0:
            raise ValueError(f"Missing end of {signature}")
        end += len(".end method")
        body = source[begin:end]
        locals_match = re.search(r"^    \.locals (\d+)\n", body, flags=re.MULTILINE)
        if not locals_match or int(locals_match.group(1)) < 1:
            raise ValueError(f"Unexpected register allocation in {signature}")
        if position == "return":
            anchor = "    return-void\n"
            if body.count(anchor) != 1:
                raise ValueError(f"Unexpected returns in {signature}")
            body = body.replace(anchor, _hook(label, helper_method) + anchor, 1)
        else:
            at = locals_match.end()
            body = body[:at] + "\n" + _hook(label, helper_method) + body[at:]
        source = source[:begin] + body + source[end:]
    return source


def patch_startup_permissions(source: str) -> str:
    """Align the startup permission gate with the original service's checks.

    This removes only two permissions that Android cannot grant in a runtime
    dialog. The unchanged manifest and all normal/dangerous permission checks
    remain in place. The code is pinned to the supplied APK's exact smali.
    """
    declaration = ".method static constructor <clinit>()V\n"
    if source.count(declaration) != 1:
        raise ValueError("Expected one MainActivity static initializer")
    begin = source.index(declaration)
    end = source.find(".end method", begin)
    if end < 0:
        raise ValueError("Missing MainActivity initializer end")
    end += len(".end method")
    initializer = source[begin:end]
    pairs = re.findall(r'^    const-string v(\d+), "(android\.permission\.[^"]+)"$',
                       initializer, flags=re.MULTILINE)
    registers = {int(register): permission for register, permission in pairs}
    expected = dict(enumerate(ORIGINAL_STARTUP_PERMISSIONS))
    if (len(pairs) != len(expected) or registers != expected
            or "    .locals 14\n" not in initializer
            or "    filled-new-array/range {v0 .. v13}, [Ljava/lang/String;\n" not in initializer
            or "    sput-object v0, Lcom/transsion/intercom/view/activity/MainActivity;->E:[Ljava/lang/String;\n"
            not in initializer):
        raise ValueError("Unexpected MainActivity startup permissions")
    lines = [declaration.rstrip("\n"), f"    .locals {len(STARTUP_PERMISSIONS)}", ""]
    for index, permission in enumerate(STARTUP_PERMISSIONS):
        lines += [f'    const-string v{index}, "{permission}"', ""]
    lines += [
        f"    filled-new-array/range {{v0 .. v{len(STARTUP_PERMISSIONS) - 1}}}, [Ljava/lang/String;",
        "",
        "    move-result-object v0",
        "",
        "    sput-object v0, Lcom/transsion/intercom/view/activity/MainActivity;->E:[Ljava/lang/String;",
        "",
        "    return-void",
        ".end method",
    ]
    source = source[:begin] + "\n".join(lines) + source[end:]

    declaration = ".method public final onCreate(Landroid/os/Bundle;)V\n"
    if source.count(declaration) != 1:
        raise ValueError("Expected one MainActivity onCreate")
    begin = source.index(declaration)
    end = source.find(".end method", begin)
    if end < 0:
        raise ValueError("Missing MainActivity onCreate end")
    end += len(".end method")
    body = source[begin:end]
    old_loop = "    :goto_0\n    const/16 v3, 0xe\n\n    if-ge v2, v3, :cond_1"
    new_loop = "    :goto_0\n    array-length v3, v0\n\n    if-ge v2, v3, :cond_1"
    if body.count(old_loop) != 1:
        raise ValueError("Unexpected MainActivity permission loop")
    body = body.replace(old_loop, new_loop, 1)
    return source[:begin] + body + source[end:]


def patch_audio_compat_smali(source: str) -> str:
    """Handle only the vendor listener constructor failure reported on device.

    A matching error happens before the listener is registered. On that path
    null the manager field so the original onDestroy null-check skips unregister.
    All other errors propagate. Compatible devices retain the original listener.
    """
    if AUDIO_COMPAT_CLASS in source or ":catch_arena_audio_compat" in source:
        raise ValueError("Service appears to have the audio compatibility patch already")
    declaration = ".method public final onCreate()V\n"
    if source.count(declaration) != 1:
        raise ValueError("Expected one Bluetooth service onCreate")
    begin = source.index(declaration)
    end = source.find(".end method", begin)
    if end < 0:
        raise ValueError("Missing Bluetooth service onCreate end")
    end += len(".end method")
    body = source[begin:end]
    if "    .locals 6\n" not in body:
        raise ValueError("Unexpected Bluetooth service register allocation")
    original = (
        "    iget-object v0, p0, Lcom/transsion/intercom/service/BtChatService;->b:Lcom/transsion/hubsdk/aosp/media/TranAospAudioManager;\n\n"
        "    if-eqz v0, :cond_9\n\n"
        "    iget-object p0, p0, Lcom/transsion/intercom/service/BtChatService;->H:Lx2/m;\n\n"
        '    const-string v1, "com.transsion.intercom"\n\n'
        "    invoke-virtual {v0, v1, p0}, Lcom/transsion/hubsdk/aosp/media/TranAospAudioManager;->registerAudioModeChangeListeners(Ljava/lang/String;Lcom/transsion/hubsdk/api/media/TranAudioManager$ITranAudioModeChangeListener;)V\n\n"
        "    :cond_9\n    return-void\n"
    )
    cleanup = (
        "    iget-object v2, p0, Lcom/transsion/intercom/service/BtChatService;->b:Lcom/transsion/hubsdk/aosp/media/TranAospAudioManager;\n\n"
        "    if-eqz v2, :cond_c\n\n"
        '    const-string v4, "com.transsion.intercom"\n\n'
        "    invoke-virtual {v2, v4}, Lcom/transsion/hubsdk/aosp/media/TranAospAudioManager;->unregisterAudioModeChangeListeners(Ljava/lang/String;)V\n"
    )
    if body.count(original) != 1 or source.count(cleanup) != 1:
        raise ValueError("Unexpected Bluetooth service audio registration or cleanup")
    replacement = (
        "    iget-object v0, p0, Lcom/transsion/intercom/service/BtChatService;->b:Lcom/transsion/hubsdk/aosp/media/TranAospAudioManager;\n\n"
        "    if-eqz v0, :cond_9\n\n"
        "    iget-object v2, p0, Lcom/transsion/intercom/service/BtChatService;->H:Lx2/m;\n\n"
        '    const-string v1, "com.transsion.intercom"\n\n'
        "    :try_arena_audio_compat\n"
        "    invoke-virtual {v0, v1, v2}, Lcom/transsion/hubsdk/aosp/media/TranAospAudioManager;->registerAudioModeChangeListeners(Ljava/lang/String;Lcom/transsion/hubsdk/api/media/TranAudioManager$ITranAudioModeChangeListener;)V\n"
        "    :end_arena_audio_compat\n"
        "    .catch Ljava/lang/NoSuchMethodError; {:try_arena_audio_compat .. :end_arena_audio_compat} :catch_arena_audio_compat\n"
        "    goto :cond_9\n\n"
        "    :catch_arena_audio_compat\n"
        "    move-exception v0\n\n"
        f"    invoke-static {{v0}}, {AUDIO_COMPAT_CLASS}->isReportedMissingConstructor(Ljava/lang/NoSuchMethodError;)Z\n\n"
        "    move-result v1\n\n"
        "    if-eqz v1, :rethrow_arena_audio_compat\n\n"
        "    const/4 v1, 0x0\n\n"
        "    iput-object v1, p0, Lcom/transsion/intercom/service/BtChatService;->b:Lcom/transsion/hubsdk/aosp/media/TranAospAudioManager;\n\n"
        '    const-string v1, "BtChatService"\n\n'
        '    const-string v2, "Audio-mode listener unavailable: incompatible vendor framework"\n\n'
        "    invoke-static {v1, v2, v0}, Landroid/util/Log;->w(Ljava/lang/String;Ljava/lang/String;Ljava/lang/Throwable;)I\n\n"
        "    goto :cond_9\n\n"
        "    :rethrow_arena_audio_compat\n"
        "    throw v0\n\n"
        "    :cond_9\n    return-void\n"
    )
    body = body.replace(original, replacement, 1)
    return source[:begin] + body + source[end:]


def patch_diagnostic_app_smali(source: str) -> str:
    """Install a guarded, opt-in crash recorder immediately after Application.onCreate."""
    if DIAGNOSTIC_CLASS in source:
        raise ValueError("Application appears to have a diagnostic hook already")
    declaration = ".method public final onCreate()V\n"
    if source.count(declaration) != 1:
        raise ValueError("Expected one Application onCreate")
    begin = source.index(declaration)
    end = source.find(".end method", begin)
    if end < 0:
        raise ValueError("Missing Application onCreate end")
    end += len(".end method")
    body = source[begin:end]
    anchor = (
        "    .locals 14\n\n"
        "    const/4 v0, 0x1\n\n"
        "    invoke-super {p0}, Landroid/app/Application;->onCreate()V\n\n"
        '    const-string v1, "App"\n'
    )
    if body.count(anchor) != 1:
        raise ValueError("Unexpected Application onCreate register allocation or shape")
    replacement = (
        "    .locals 14\n\n"
        "    const/4 v0, 0x1\n\n"
        "    invoke-super {p0}, Landroid/app/Application;->onCreate()V\n\n"
        "    :try_arena_diagnostic_install\n"
        f"    invoke-static {{p0}}, {DIAGNOSTIC_CLASS}->install(Landroid/content/Context;)V\n"
        "    :end_arena_diagnostic_install\n"
        "    .catch Ljava/lang/Throwable; {:try_arena_diagnostic_install .. :end_arena_diagnostic_install} :catch_arena_diagnostic_install\n"
        "    goto :after_arena_diagnostic_install\n\n"
        "    :catch_arena_diagnostic_install\n"
        "    move-exception v1\n\n"
        "    :after_arena_diagnostic_install\n"
        '    const-string v1, "App"\n'
    )
    body = body.replace(anchor, replacement, 1)
    return source[:begin] + body + source[end:]


def patch_diagnostic_launcher_smali(source: str) -> str:
    """Show a saved report in the existing launcher before automatic service startup.

    Move the original post-super body to a public continuation, without changing
    its behavior, so the opt-in/report dialog can run before MainActivity starts.
    """
    if DIAGNOSTIC_CLASS in source or "arenaContinueLaunch" in source:
        raise ValueError("Launcher appears to have a diagnostic hook already")
    declaration = ".method public final onCreate(Landroid/os/Bundle;)V\n"
    if source.count(declaration) != 1:
        raise ValueError("Expected one launcher onCreate")
    begin = source.index(declaration)
    end = source.find(".end method", begin)
    if end < 0:
        raise ValueError("Missing launcher onCreate end")
    end += len(".end method")
    body = source[begin:end]
    prefix = (
        declaration + "    .locals 2\n\n"
        "    invoke-super {p0, p1}, Landroid/app/Activity;->onCreate(Landroid/os/Bundle;)V\n\n"
        '    const-string p1, "TranChatLauncherActivity"\n'
    )
    expected = (
        "    sget-boolean p1, LO2/u;->h:Z\n",
        "    invoke-virtual {p0}, Landroid/app/Activity;->getIntent()Landroid/content/Intent;\n",
        "    const-class v1, Lcom/transsion/intercom/view/activity/MainActivity;\n",
        "    invoke-virtual {v0, p1}, Landroid/content/Intent;->putExtras(Landroid/content/Intent;)Landroid/content/Intent;\n",
        "    const/high16 p1, 0x34000000\n",
        "    invoke-virtual {p0}, Landroid/app/Activity;->finish()V\n",
    )
    if (not body.startswith(prefix) or body.count("    return-void\n") != 1
            or ".catch" in body or any(body.count(part) != 1 for part in expected)):
        raise ValueError("Unexpected launcher onCreate register allocation or shape")
    # p1 is overwritten immediately after super and is only used as a scratch
    # register by the original body. It becomes v2 in the new zero-arg method.
    super_line = "    invoke-super {p0, p1}, Landroid/app/Activity;->onCreate(Landroid/os/Bundle;)V\n\n"
    tail = body.split(super_line, 1)[1].removesuffix(".end method")
    tail = re.sub(r"\bp1\b", "v2", tail)
    replacement = (
        declaration + "    .locals 2\n\n"
        "    invoke-super {p0, p1}, Landroid/app/Activity;->onCreate(Landroid/os/Bundle;)V\n\n"
        "    :try_arena_diagnostic_launcher\n"
        f"    invoke-static {{p0}}, {DIAGNOSTIC_CLASS}->showLauncher(Landroid/app/Activity;)Z\n"
        "    move-result v0\n"
        "    :end_arena_diagnostic_launcher\n"
        "    .catch Ljava/lang/Throwable; {:try_arena_diagnostic_launcher .. :end_arena_diagnostic_launcher} :catch_arena_diagnostic_launcher\n"
        "    if-nez v0, :return_arena_diagnostic_launcher\n\n"
        "    :continue_arena_diagnostic_launcher\n"
        f"    invoke-virtual {{p0}}, {LAUNCHER_CLASS}->arenaContinueLaunch()V\n\n"
        "    :return_arena_diagnostic_launcher\n"
        "    return-void\n\n"
        "    :catch_arena_diagnostic_launcher\n"
        "    move-exception v0\n"
        "    goto :continue_arena_diagnostic_launcher\n"
        ".end method\n\n"
        ".method public final arenaContinueLaunch()V\n"
        "    .locals 3\n\n" + tail + ".end method"
    )
    return source[:begin] + replacement + source[end:]


def is_signature_file(name: str) -> bool:
    """Skip root JAR-signature metadata, but keep META-INF library metadata."""
    parts = name.upper().split("/")
    if len(parts) != 2 or parts[0] != "META-INF":
        return False
    return parts[1] == "MANIFEST.MF" or parts[1].endswith((".SF", ".RSA", ".DSA", ".EC"))


def _unique_names(archive: ZipFile) -> set[str]:
    names = archive.namelist()
    if len(names) != len(set(names)):
        raise ValueError("Duplicate ZIP entry names are not supported")
    return set(names)


def _write_aligned(archive: ZipFile, info: ZipInfo, data: bytes) -> None:
    info = copy.copy(info)
    # The source APK's extras are zipalign padding. Recompute padding from the
    # new local-header offset; stored native libraries need 16-KiB alignment.
    info.extra = b""
    if info.compress_type == ZIP_STORED:
        alignment = 16384 if info.filename.startswith("lib/") and info.filename.endswith(".so") else 4
        if archive.fp is None:
            raise ValueError("Output ZIP is closed")
        name_size = len(info.filename.encode("utf-8"))
        padding = -(archive.fp.tell() + 30 + name_size) % alignment
        info.extra = bytes(padding)
    archive.writestr(info, data)


def create_aligned_archive(original: Path, primary_dex: bytes, helper_dex: bytes, output: Path) -> None:
    with ZipFile(original, "r") as source, ZipFile(output, "w", allowZip64=True) as dest:
        names = _unique_names(source)
        if "classes.dex" not in names or "classes2.dex" in names:
            raise ValueError("Expected exactly one original primary DEX and no classes2.dex")
        for info in source.infolist():
            if is_signature_file(info.filename):
                continue
            data = primary_dex if info.filename == "classes.dex" else source.read(info)
            _write_aligned(dest, info, data)
        helper = ZipInfo("classes2.dex")
        helper.compress_type = ZIP_STORED
        _write_aligned(dest, helper, helper_dex)


def check_alignment(apk: Path) -> None:
    with apk.open("rb") as raw, ZipFile(apk) as archive:
        for info in archive.infolist():
            if info.compress_type != ZIP_STORED:
                continue
            raw.seek(info.header_offset)
            header = raw.read(30)
            if len(header) != 30:
                raise ValueError(f"Truncated ZIP local header: {info.filename}")
            values = struct.unpack("<IHHHHHIIIHH", header)
            if values[0] != 0x04034B50:
                raise ValueError(f"Bad ZIP local header: {info.filename}")
            offset = info.header_offset + 30 + values[-2] + values[-1]
            alignment = 16384 if info.filename.startswith("lib/") and info.filename.endswith(".so") else 4
            if offset % alignment:
                raise ValueError(f"{info.filename} is not {alignment}-byte aligned")


def compare_contents(original: Path, output: Path, primary_dex: bytes, helper_dex: bytes) -> None:
    with ZipFile(original) as source, ZipFile(output) as result:
        old_names = _unique_names(source)
        new_names = _unique_names(result)
        if source.testzip() is not None or result.testzip() is not None:
            raise ValueError("ZIP integrity check failed")
        expected = {name for name in old_names if not is_signature_file(name)} | {"classes2.dex"}
        actual = {name for name in new_names if not is_signature_file(name)}
        if actual != expected:
            raise ValueError(f"Unexpected ZIP entries: missing={expected - actual}, extra={actual - expected}")
        for name in expected:
            if name == "classes.dex":
                data = primary_dex
            elif name == "classes2.dex":
                data = helper_dex
            else:
                data = source.read(name)
            if result.read(name) != data:
                raise ValueError(f"Unexpected changed ZIP entry: {name}")


def run(*command: str) -> None:
    print("+", " ".join(command), flush=True)
    subprocess.run(command, check=True)


def build(args: argparse.Namespace) -> None:
    source = args.apk.resolve()
    output = args.out.resolve()
    if source == output:
        raise ValueError("Output must not overwrite the supplied APK")
    if output.suffix.lower() != ".apk":
        raise ValueError("Output must have an .apk extension")
    if sha256_file(source) != EXPECTED_INPUT_SHA256:
        raise ValueError("Input SHA-256 does not match the supported UltraLink APK")
    output.parent.mkdir(parents=True, exist_ok=True)
    src = ROOT / "repeat-patch" / "src" / "com" / "arena" / "ultralink" / "repeat"
    test = ROOT / "repeat-patch" / "test" / "com" / "arena" / "ultralink" / "repeat" / "RepeatQueueTest.java"
    java = str(args.java.resolve())
    javac = [java, "-cp", str(args.javac_jar.resolve()), "com.sun.tools.javac.Main"]
    with tempfile.TemporaryDirectory(prefix="ultralink-repeat-") as tmp:
        work = Path(tmp)
        classes = work / "classes"
        test_classes = work / "test-classes"
        classes.mkdir()
        test_classes.mkdir()
        helper_sources = [src / "RepeatQueue.java", src / "RepeatPatch.java", src / "RepeatInstallFailure.java"]
        if args.diagnostic:
            diagnostic_src = ROOT / "repeat-patch" / "src" / "com" / "arena" / "ultralink" / "diagnostic"
            helper_sources += [diagnostic_src / "CrashReportFormatter.java", diagnostic_src / "CrashDiagnostic.java"]
        if args.audio_compat:
            compat_src = ROOT / "repeat-patch" / "src" / "com" / "arena" / "ultralink" / "compat"
            helper_sources.append(compat_src / "AudioModeCompatibility.java")
        run(*javac, "-bootclasspath", str(args.android_jar.resolve()), "-source", "1.8", "-target", "1.8",
            "-d", str(classes), *(str(path) for path in helper_sources))
        run(*javac, "-bootclasspath", str(args.android_jar.resolve()), "-source", "1.8", "-target", "1.8",
            "-classpath", str(classes), "-d", str(test_classes), str(test))
        run(java, "-cp", f"{classes}:{test_classes}", "com.arena.ultralink.repeat.RepeatQueueTest")
        if args.audio_compat:
            compat_test = (ROOT / "repeat-patch" / "test" / "com" / "arena" / "ultralink" /
                           "compat" / "AudioModeCompatibilityTest.java")
            run(*javac, "-bootclasspath", str(args.android_jar.resolve()), "-source", "1.8", "-target", "1.8",
                "-classpath", str(classes), "-d", str(test_classes), str(compat_test))
            run(java, "-cp", f"{classes}:{test_classes}",
                "com.arena.ultralink.compat.AudioModeCompatibilityTest")
        # Exercise UI wiring on small JVM fakes as well. These fakes are never
        # bundled into the APK and are not a replacement for an Android device.
        fake_classes = work / "fake-classes"
        fake_classes.mkdir()
        fake_sources = sorted((ROOT / "repeat-patch" / "test-fakes").rglob("*.java"))
        if not fake_sources:
            raise ValueError("Fake-Android smoke test sources are missing")
        sources_file = work / "fake-sources.txt"
        sources_file.write_text("\n".join('"' + str(p).replace('\\', '\\\\').replace('"', '\\"') + '"'
                                          for p in fake_sources), encoding="utf-8")
        run(*javac, "-bootclasspath", str(args.android_jar.resolve()), "-source", "1.8", "-target", "1.8",
            "-classpath", str(classes), "-d", str(fake_classes), "@" + str(sources_file))
        run(java, "-cp", f"{fake_classes}:{classes}", "com.arena.ultralink.repeat.RepeatPatchSmokeTest")
        if args.diagnostic:
            diagnostic_fakes = work / "diagnostic-fakes"
            diagnostic_fakes.mkdir()
            diagnostic_fake_sources = sorted((ROOT / "repeat-patch" / "diagnostic-test-fakes").rglob("*.java"))
            if not diagnostic_fake_sources:
                raise ValueError("Diagnostic fake-Android test sources are missing")
            diagnostic_sources_file = work / "diagnostic-sources.txt"
            diagnostic_sources_file.write_text(
                "\n".join('"' + str(p).replace('\\', '\\\\').replace('"', '\\"') + '"'
                          for p in diagnostic_fake_sources), encoding="utf-8")
            run(*javac, "-bootclasspath", str(args.android_jar.resolve()), "-source", "1.8", "-target", "1.8",
                "-classpath", str(classes), "-d", str(diagnostic_fakes), "@" + str(diagnostic_sources_file))
            run(java, "-cp", f"{diagnostic_fakes}:{classes}",
                "com.arena.ultralink.diagnostic.CrashDiagnosticSmokeTest")
        helper_dex = work / "classes2.dex"
        run(java, "-cp", str(args.dx_jar.resolve()), "com.android.dx.command.Main", "--dex",
            f"--output={helper_dex}", str(classes))
        decoded = work / "decoded"
        run(java, "-jar", str(args.apktool_jar.resolve()), "d", "-f", "-r", "-o", str(decoded), str(source))
        smali = decoded / CHAT_SMALI
        smali.write_text(patch_chat_smali(smali.read_text(encoding="utf-8")), encoding="utf-8")
        main_smali = decoded / MAIN_SMALI
        main_smali.write_text(patch_startup_permissions(main_smali.read_text(encoding="utf-8")),
                              encoding="utf-8")
        if args.audio_compat:
            service_smali = decoded / SERVICE_SMALI
            service_smali.write_text(patch_audio_compat_smali(service_smali.read_text(encoding="utf-8")),
                                     encoding="utf-8")
        if args.diagnostic:
            app_smali = decoded / APP_SMALI
            app_smali.write_text(patch_diagnostic_app_smali(app_smali.read_text(encoding="utf-8")),
                                 encoding="utf-8")
            launcher_smali = decoded / LAUNCHER_SMALI
            launcher_smali.write_text(
                patch_diagnostic_launcher_smali(launcher_smali.read_text(encoding="utf-8")), encoding="utf-8")
        rebuilt = work / "rebuilt.apk"
        run(java, "-jar", str(args.apktool_jar.resolve()), "b", str(decoded), "-o", str(rebuilt))
        with ZipFile(rebuilt) as archive:
            primary = archive.read("classes.dex")
        helper = helper_dex.read_bytes()
        check_dex(primary)
        check_dex(helper)
        unsigned = work / "aligned-unsigned.apk"
        create_aligned_archive(source, primary, helper, unsigned)
        check_alignment(unsigned)
        compare_contents(source, unsigned, primary, helper)
        signed = work / "signed.apk"
        run(java, "-jar", str(args.apksigner_jar.resolve()), "sign", "--min-sdk-version", "33",
            "--v1-signing-enabled", "false", "--v2-signing-enabled", "true", "--v3-signing-enabled", "true",
            "--v4-signing-enabled", "false", "--key", str(args.key.resolve()), "--cert", str(args.cert.resolve()),
            "--in", str(unsigned), "--out", str(signed))
        run(java, "-jar", str(args.apksigner_jar.resolve()), "verify", "--min-sdk-version", "24",
            "--verbose", "--print-certs", str(signed))
        check_alignment(signed)
        compare_contents(source, signed, primary, helper)
        if sha256_file(source) != EXPECTED_INPUT_SHA256:
            raise ValueError("The input APK changed during the build")
        # Do not replace a previously valid output with a partial or unverified file.
        fd, temporary_name = tempfile.mkstemp(prefix=f".{output.name}.", suffix=".tmp", dir=output.parent)
        os.close(fd)
        temporary_output = Path(temporary_name)
        try:
            shutil.copyfile(signed, temporary_output)
            temporary_output.chmod(0o644)
            os.replace(temporary_output, output)
        finally:
            temporary_output.unlink(missing_ok=True)
    print(f"Output: {output}\nSHA-256: {sha256_file(output)}", flush=True)


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--diagnostic", action="store_true",
                        help="Build an opt-in, on-device Java-crash diagnostic; this is not a crash fix")
    parser.add_argument("--audio-compat", action="store_true",
                        help="Handle the reported Transsion audio-listener ABI error (may affect call monitoring)")
    for flag, description in [
        ("apk", "Original UltraLink APK"),
        ("out", "Output APK"),
        ("java", "Java executable"),
        ("javac-jar", "JDK 8 tools.jar containing javac"),
        ("android-jar", "Android platform jar used as boot class path"),
        ("dx-jar", "dx 1.16 jar"),
        ("apktool-jar", "Apktool 2.4.1 jar"),
        ("apksigner-jar", "Android apksigner jar"),
        ("key", "Signing private key in PKCS#8 format"),
        ("cert", "Signing certificate in X.509 PEM format"),
    ]:
        parser.add_argument("--" + flag, type=Path, required=True, help=description)
    build(parser.parse_args())


if __name__ == "__main__":
    main()
