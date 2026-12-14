#!/usr/bin/env python3
"""Produce a reproducible, read-only inventory of an Android APK.

This tool parses metadata and ZIP entries. It does not execute the APK, verify
its Android signing schemes, decompile code, or make network requests.
"""

from __future__ import annotations

import argparse
import hashlib
import json
import sys
from pathlib import Path
from typing import Any
from zipfile import BadZipFile, ZipFile

ANDROID_NS = "{http://schemas.android.com/apk/res/android}"


def sha256_file(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as source:
        for block in iter(lambda: source.read(1024 * 1024), b""):
            digest.update(block)
    return digest.hexdigest()


def zip_inventory(path: Path) -> dict[str, Any]:
    with ZipFile(path) as archive:
        entries = archive.namelist()
        bad_entry = archive.testzip()
        libraries = sorted(name for name in entries if name.startswith("lib/") and name.endswith(".so"))
        abis = sorted({name.split("/")[1] for name in libraries})
        return {
            "entry_count": len(entries),
            "first_corrupt_entry": bad_entry,
            "dex_files": sorted(name for name in entries if "/" not in name and name.endswith(".dex")),
            "native_abis": abis,
            "native_libraries": libraries,
            "sql_assets": sorted(name for name in entries if name.startswith("assets/") and name.endswith(".sql")),
        }


def declared_components(manifest: Any) -> dict[str, list[dict[str, Any]]]:
    application = manifest.find("application")
    result: dict[str, list[dict[str, Any]]] = {}
    for kind in ("activity", "activity-alias", "service", "receiver", "provider"):
        components: list[dict[str, Any]] = []
        if application is not None:
            for element in application.findall(kind):
                components.append(
                    {
                        "name": element.get(ANDROID_NS + "name"),
                        # None means the attribute was absent, not that it was false.
                        "declared_exported": element.get(ANDROID_NS + "exported"),
                        "declared_permission": element.get(ANDROID_NS + "permission"),
                    }
                )
        result[kind] = sorted(components, key=lambda item: item["name"] or "")
    return result


def android_inventory(path: Path) -> dict[str, Any]:
    try:
        from loguru import logger
        from androguard.core.apk import APK
    except ImportError as exc:
        raise RuntimeError(
            "APK metadata requires Androguard. Install it with "
            "'python -m pip install -r requirements-analysis.txt'."
        ) from exc

    logger.remove()
    apk = APK(str(path))
    if not apk.is_valid_APK():
        raise ValueError("The ZIP does not contain a valid Android manifest.")

    manifest = apk.get_android_manifest_xml()
    application = manifest.find("application")
    features = []
    for element in manifest.findall("uses-feature"):
        features.append(
            {
                "name": element.get(ANDROID_NS + "name"),
                "declared_required": element.get(ANDROID_NS + "required"),
            }
        )

    certificates: dict[str, list[str]] = {}
    for scheme, certs in (
        ("v2", apk.get_certificates_der_v2()),
        ("v3", apk.get_certificates_der_v3()),
    ):
        certificates[scheme] = sorted(hashlib.sha256(cert).hexdigest() for cert in certs)

    return {
        "package": apk.get_package(),
        "label": apk.get_app_name(),
        "version_name": apk.get_androidversion_name(),
        "version_code": apk.get_androidversion_code(),
        "min_sdk": apk.get_min_sdk_version(),
        "target_sdk": apk.get_target_sdk_version(),
        "compile_sdk": manifest.get(ANDROID_NS + "compileSdkVersion"),
        "launcher_activity": apk.get_main_activity(),
        "declared_allow_backup": application.get(ANDROID_NS + "allowBackup") if application is not None else None,
        "permissions": sorted(set(apk.get_permissions())),
        "features": sorted(features, key=lambda item: item["name"] or ""),
        "components": declared_components(manifest),
        # Parsing a certificate is not equivalent to verifying an APK signature.
        "parsed_signer_certificate_sha256_not_verified": certificates,
    }


def build_inventory(path: Path) -> dict[str, Any]:
    if not path.is_file():
        raise ValueError(f"File not found: {path}")
    return {
        "file": {"name": path.name, "size_bytes": path.stat().st_size, "sha256": sha256_file(path)},
        "archive": zip_inventory(path),
        "android": android_inventory(path),
    }


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path, help="Path to the APK (its filename extension does not matter)")
    args = parser.parse_args(argv)
    try:
        inventory = build_inventory(args.apk)
    except (OSError, BadZipFile, RuntimeError, ValueError) as exc:
        print(f"Error: {exc}", file=sys.stderr)
        return 1
    print(json.dumps(inventory, ensure_ascii=False, indent=2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
