# NP Manager Replica (Kotlin) — Release APK

The Android/Kotlin project from `np-kotlin-github.zip` lives in
[`np_kotlin/`](np_kotlin/) (package `com.npreplica.manager`, Jetpack Compose +
NDK SHA-256 JNI core, "Stage 1" as described in `np_kotlin/README.md`).

**Release APK builds run on GitHub Actions**
(`.github/workflows/build-apk.yml`): JDK 17 + Android SDK 34 + NDK
27.0.12077973 + CMake 3.22.1, then `./gradlew :app:assembleRelease`.
The built APK is uploaded as a workflow artifact, and published on the
GitHub Release linked from this branch.

Signing: if the `RELEASE_KEYSTORE_BASE64` / `RELEASE_STORE_PASSWORD` /
`RELEASE_KEY_ALIAS` / `RELEASE_KEY_PASSWORD` repository secrets are set, the
release APK is signed with that keystore; otherwise it falls back to the
project's included `debug.keystore`, so the APK is always signed and
installable (create your own keystore before any public distribution).

**1.1.0-stage2** additionally wires the NP Manager-style toolset into the UI
(Tools hub + long-press file actions): APK Info, APK Editor (edit
versionCode/versionName in the binary manifest and re-sign), AXML viewer,
Sign APK with your own keystore, APK Compare, APKS/XAPK conversion, DEX
Tools (baksmali/smali on-device), string Toolbox and Device Info — see the
Stage 2 row in `np_kotlin/README.md`.

---

# Buss simulator information

## Main Key Point

*  No Need to Setup OBB :- No Need to Download or Setup Extra OBB file.
*  apk + obb inbuilt :- If You Install Single file it Will Automatically Setup OBB.
*  I Increase 🤑 :- I Increase Money 50,000$
*  Reduce Size
*  Optimise Performance

Enjoy 😊
