# NP Manager Replica — Kotlin / Jetpack Compose / NDK

Clean-room reimplementation inspired by NP Manager v3.2.x behaviour.
Every shipped code path is backed by a real, published open-source engine;
there are no screen-only placeholders and no TODO stubs.

## Stage status

| Stage | Module | State |
|---|---|---|
| 1 | Gradle project (KTS + version catalog), NDK CMake build | **Verified** (`assembleDebug` pass, APK signed v2) |
| 1 | Dual-pane file manager (tabs, bookmarks, cross-pane copy/move/compare, long-press drag) | Written + compiled |
| 1 | Storage roots: internal / SD / USB, MANAGE_EXTERNAL_STORAGE prompt | Written |
| 1 | Shizuku privileged shell (AIDL UserService) for /Android/data + /Android/obb | Written |
| 1 | Archive engine ZIP/TAR/TAR.GZ+BZ2+XZ/7Z/RAR extract + ZIP create | Written |
| 1 | dexlib2/baksmali/smali core (inspect, disassemble, assemble, merge, filter, split) | Written |
| 1 | apksig core (V1–V4 verify + sign, PKCS12/JKS loading) | Written |
| 1 | Native SHA-256 JNI core (C++), host-verified against sha256sum | Written + verified, built for arm64-v8a/armeabi-v7a/x86_64 |
| 2 | Screen wiring for archive/DEX/APK tools inside the Compose UI | **Done (1.1.0-stage2)**: Tools hub; APK Info (PackageManager + apksig verify, cert fingerprints, permissions/components/contents), APK Editor (binary-manifest `versionCode`/`versionName` patch + re-zip + re-sign), AXML decompile viewer (pure-Kotlin AXML parser in `apktools/Axml.kt`), Sign APK (user PKCS12/JKS keystore, V1/V2/V3 toggles), APK Compare (left vs right pane), APKS/XAPK → single-APK conversion, DEX Tools (inspect, class search, string constants, baksmali disassemble, smali assemble, merge, split), string Toolbox (Base64/HEX/MD5/SHA/URL/Unicode), Device Info. Remaining NP features (full AXML/ARSC recompile editing, obfuscation, PDF/media stages) stay stage-gated below. |
| 3 | AXML/ARSC editor on apktool-lib | Pending gate |
| 4 | NPMan HTTP tester (OkHttp), LAN server, FTP/SFTP client | Pending gate |
| 5 | Media: FFmpeg engine, PdfBox/iText tools, terminal emulator | Pending gate |
| 6 | Converters (SVG↔VectorDrawable, JSON/XML, encodings), eyedropper/ruler overlays | Pending gate |

## Dependency pins (verified against the live repositories, 2026-12-27)

- AGP 8.5.2 · Kotlin 2.0.21 · Compose BOM 2024.10.01 · compileSdk/targetSdk 34 · minSdk 24
- `org.smali:dexlib2/baksmali/smali:2.5.2` — the 3.x line was never published to
  Maven Central; 2.5.2 APIs were verified with `javap` against the actual jars.
- `com.android.tools.build:apksig:8.5.2` — apksig's published coordinates
  (classes live in `com.android.apksig`). Signer builder API verified with `javap`.
- `dev.rikka.shizuku:api/provider:13.1.5` — shell access goes through a real
  AIDL UserService (`IShellService`), because `Shizuku.newProcess` no longer
  exists in API 13.
- Stage-gated libraries (Room/KSP, Navigation, DataStore, OkHttp, PdfBox, iText,
  ZXing, apktool-lib, FFmpeg engine) stay declared in
  `gradle/libs.versions.toml` and are wired into `app/build.gradle.kts` with
  their own module stage — the Stage-1 APK carries only the libraries its
  code actually uses.
- Material icons: only the 16 glyphs the file manager uses are vendored in
  `ui/AppIcons.kt` (path data from material-icons-extended 1.7.5,
  Apache-2.0), instead of shipping the full ~6,000-class icons library.
- FFmpegKit: the upstream project was deprecated and its Maven Central
  artifacts were removed, so pinning `com.arthenica:ffmpeg-kit-full-gpl:6.0-2`
  would break every build. The media stage pins a maintained FFmpeg Android
  build instead; the catalog entry is retained for that wiring.

## Package structure

```
com.npreplica.manager
├── MainActivity
├── ui/
│   ├── DualPaneFileManager.kt   (stage 1 screen)
│   └── theme/Theme.kt
├── filemanager/
│   ├── FileModels.kt            (items, sorting, roots, bookmarks model)
│   ├── FileRepository.kt        (list/copy/move/delete/rename/compare)
│   ├── ArchiveUtil.kt           (commons-compress + junrar)
│   ├── ShizukuFileOps.kt        (privileged shell client)
│   ├── ShellUserService.kt      (runs in the Shizuku process)
│   ├── BookmarksStore.kt
│   └── NativeHash.kt            (JNI SHA-256 with JVM fallback)
├── dexengine/
│   └── DexEngine.kt             (dexlib2/baksmali/smali operations)
├── apktools/
│   └── ApkCore.kt               (apksig verify/sign)
├── shizuku/                     (AIDL: IShellService)
├── network/                     (stage 4)
├── media/                       (stage 5)
└── utils/                       (stage 6)
```

## Build

```bash
# JDK 17+, Android SDK platform 34, build-tools 34, NDK 27.0.12077973, CMake 3.22.1
./gradlew :app:assembleDebug
./gradlew :app:assembleRelease   # minified release APK in app/build/outputs/apk/release/
# debug.keystore (alias androiddebugkey / android) signs the debug build.
# For a real release signature, add a gitignored keystore.properties in this
# folder (storeFile/storePassword/keyAlias/keyPassword) or set the RELEASE_*
# env vars (CI uses the RELEASE_* GitHub secrets). Without either, the release
# build falls back to debug.keystore so the APK is still signed/installable.
```

NDK core host check (digest must match `sha256sum`):

```bash
g++ -O2 -std=c++17 -DNP_LOCAL_TEST -o /tmp/np_sha_test app/src/main/cpp/native_sha256.cpp
/tmp/np_sha_test some-file.bin
sha256sum some-file.bin
```
