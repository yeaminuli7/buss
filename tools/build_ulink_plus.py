#!/usr/bin/env python3
"""Build and verify the separate, experimental Ulink+ APK.

This does not use or modify the original UltraLink APK. All dependencies and the
private signing key are supplied explicitly. Host tests use fake Bluetooth
classes and do not demonstrate real Android or UltraLink compatibility.
"""
from __future__ import annotations

import argparse
import hashlib
import shutil
import subprocess
import tempfile
from pathlib import Path
from zipfile import ZIP_STORED, ZipFile, ZipInfo

from build_repeat_apk import _unique_names, _write_aligned, check_alignment, check_dex

ROOT = Path(__file__).resolve().parents[1]
PROJECT = ROOT / "ulink-plus"
SOURCE_PACKAGE = "io.github.yeaminuli7.ulinkplus"
APP_PACKAGE = "io.github.yeaminuli7.ulinkplus.preview"


def run(*command: str, capture: bool = False) -> str:
    print("+", " ".join(command), flush=True)
    completed = subprocess.run(command, check=True, text=True,
                               stdout=subprocess.PIPE if capture else None)
    return completed.stdout if capture else ""


def required_file(path: Path, name: str) -> Path:
    path = path.resolve()
    if not path.is_file():
        raise ValueError(f"{name} not found: {path}")
    return path


def validate_output(path: Path) -> Path:
    out = path.resolve()
    if out.suffix.lower() != ".apk":
        raise ValueError("Output must end in .apk")
    protected = {(ROOT / f"artifacts/UlinkPlus-{v}-experimental.apk").resolve() for v in ("0.1.0", "0.2.0")}
    if out in protected or out.exists():
        raise ValueError("Refusing to overwrite an existing or previously published APK; choose a new output path")
    return out


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    for flag in ("java", "javac-jar", "android-jar", "legacy-android-jar", "dx-jar", "aapt", "apksigner-jar", "key", "cert", "out"):
        parser.add_argument("--" + flag, type=Path, required=True)
    args = parser.parse_args()
    java = str(required_file(args.java, "Java"))
    javac_jar = str(required_file(args.javac_jar, "javac jar"))
    android = str(required_file(args.android_jar, "Android 35 platform jar"))
    legacy_android = str(required_file(args.legacy_android_jar, "Android 23 platform jar"))
    dx = str(required_file(args.dx_jar, "dx jar"))
    aapt = str(required_file(args.aapt, "aapt"))
    signer = str(required_file(args.apksigner_jar, "apksigner"))
    key = str(required_file(args.key, "private signing key"))
    cert = str(required_file(args.cert, "signing certificate"))
    out = validate_output(args.out)
    out.parent.mkdir(parents=True, exist_ok=True)
    run("python3", str(ROOT / "tools/generate_ulink_catalog.py"), "--check")

    javac = (java, "-cp", javac_jar, "com.sun.tools.javac.Main", "-encoding", "UTF-8",
             "-source", "1.8", "-target", "1.8")
    app_sources = sorted((PROJECT / "src").rglob("*.java"))
    fake_sources = sorted((PROJECT / "test-fakes").rglob("*.java"))
    test_sources = sorted((PROJECT / "test").rglob("*.java"))
    if not app_sources or not fake_sources or not test_sources:
        raise ValueError("App sources or host tests are missing")

    with tempfile.TemporaryDirectory(prefix="ulink-plus-build-") as temp:
        work = Path(temp)
        classes, fakes, tests = (work / name for name in ("classes", "fakes", "tests"))
        for path in (classes, fakes, tests):
            path.mkdir()
        run(*javac, "-bootclasspath", android, "-d", str(classes), *(str(p) for p in app_sources))

        # Android 23 cannot compile the guarded API-33 registerReceiver overload.
        # In a temporary copy ONLY, replace that guarded branch and inline the
        # new permission string constants, then compile all remaining references
        # against the Android 23 stubs. This is not a device/runtime test.
        legacy_src, legacy_classes = work / "legacy-src", work / "legacy-classes"
        legacy_src.mkdir()
        legacy_classes.mkdir()
        legacy_files = []
        for source in app_sources:
            code = source.read_text(encoding="utf-8")
            if source.name == "MainActivity.java":
                branch = ("if (Build.VERSION.SDK_INT >= 33) registerReceiver(bluetoothReceiver, filter, "
                          "Context.RECEIVER_EXPORTED);\n            else registerReceiver(bluetoothReceiver, filter);")
                if code.count(branch) != 1:
                    raise ValueError("Guarded receiver branch changed; review API-23 check")
                code = code.replace(branch, "registerReceiver(bluetoothReceiver, filter);")
                for name in ("BLUETOOTH_CONNECT", "BLUETOOTH_SCAN", "BLUETOOTH_ADVERTISE"):
                    field = "Manifest.permission." + name
                    if field not in code:
                        raise ValueError("Expected guarded Bluetooth permission reference: " + name)
                    code = code.replace(field, '"android.permission.' + name + '"')
            target = legacy_src / source.name
            target.write_text(code, encoding="utf-8")
            legacy_files.append(target)
        run(*javac, "-bootclasspath", legacy_android, "-d", str(legacy_classes), *(str(p) for p in legacy_files))
        print("API-23 source reference check passed (guarded new API replaced; not a runtime test).")
        run(*javac, "-bootclasspath", android, "-d", str(fakes), *(str(p) for p in fake_sources))
        run(*javac, "-bootclasspath", f"{fakes}:{android}", "-classpath", str(classes), "-d", str(tests),
            *(str(p) for p in test_sources))
        for test in ("WireProtocolTest", "AppPreferencesTest", "AppTextTest", "RepeatEngineTest", "BluetoothSessionTest", "MainActivitySmokeTest"):
            run(java, "-cp", f"{fakes}:{classes}:{tests}", SOURCE_PACKAGE + "." + test)

        dex = work / "classes.dex"
        run(java, "-cp", dx, "com.android.dx.command.Main", "--dex", f"--output={dex}", str(classes))
        dex_bytes = dex.read_bytes()
        check_dex(dex_bytes)
        base = work / "base.apk"
        run(aapt, "package", "-f", "-M", str(PROJECT / "AndroidManifest.xml"), "-I", android,
            "-S", str(PROJECT / "res"), "-F", str(base))
        unsigned = work / "unsigned.apk"
        with ZipFile(base) as source, ZipFile(unsigned, "w") as dest:
            names = _unique_names(source)
            if "classes.dex" in names or "AndroidManifest.xml" not in names:
                raise ValueError("Unexpected packaged resources")
            for info in source.infolist():
                _write_aligned(dest, info, source.read(info))
            info = ZipInfo("classes.dex")
            info.compress_type = ZIP_STORED
            _write_aligned(dest, info, dex_bytes)
        check_alignment(unsigned)
        signed = work / "signed.apk"
        run(java, "-jar", signer, "sign", "--min-sdk-version", "23", "--v1-signing-enabled", "true",
            "--v2-signing-enabled", "true", "--v3-signing-enabled", "true", "--v4-signing-enabled", "false",
            "--key", key, "--cert", cert, "--in", str(unsigned), "--out", str(signed))
        verification = run(java, "-jar", signer, "verify", "--min-sdk-version", "23", "--verbose",
                           "--print-certs", str(signed), capture=True)
        print(verification)
        if "Verified using v1 scheme (JAR signing): true" not in verification:
            raise ValueError("APK Signature Scheme v1 verification failed (needed on API 23)")
        if "Verified using v2 scheme (APK Signature Scheme v2): true" not in verification:
            raise ValueError("APK Signature Scheme v2 verification failed")
        if "Verified using v3 scheme (APK Signature Scheme v3): true" not in verification:
            raise ValueError("APK Signature Scheme v3 verification failed")
        check_alignment(signed)
        with ZipFile(signed) as archive:
            _unique_names(archive)
            if archive.testzip() is not None or archive.read("classes.dex") != dex_bytes:
                raise ValueError("Final ZIP or DEX verification failed")
            if any(name.startswith("lib/") and name.endswith(".so") for name in archive.namelist()):
                raise ValueError("Unexpected native library in the independent build")
        badging = run(aapt, "dump", "badging", str(signed), capture=True)
        print(badging)
        for expected in (f"name='{APP_PACKAGE}'", "versionCode='1'", "versionName='0.3.0-experimental'",
                         "sdkVersion:'23'", "targetSdkVersion:'35'", "application-label:'Ulink+ Preview'",
                         f"launchable-activity: name='{SOURCE_PACKAGE}.MainActivity'"):
            if expected not in badging:
                raise ValueError("Unexpected APK manifest: " + expected)
        if "android.permission.INTERNET" in badging or "BLUETOOTH_PRIVILEGED" in badging:
            raise ValueError("Unexpected permission")
        resources = run(aapt, "dump", "resources", str(signed), capture=True)
        for icon in ("ic_app", "ic_power", "ic_settings", "ic_search", "ic_globe", "ic_back"):
            if f"{APP_PACKAGE}:drawable/{icon}:" not in resources:
                raise ValueError("Missing dynamically loaded drawable: " + icon)
        with signed.open("rb") as source, out.open("xb") as destination:
            shutil.copyfileobj(source, destination)
    print(f"APK: {out}")
    print("SHA-256:", hashlib.sha256(out.read_bytes()).hexdigest())
    print("Host tests are not Android runtime, radio, or UltraLink interoperability tests.")


if __name__ == "__main__":
    main()
