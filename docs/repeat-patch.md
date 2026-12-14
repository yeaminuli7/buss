# Unofficial UltraLink repeat-message patch

This is a modification of the **supplied UltraLink 2.0.4.11 APK**, not a separate app. It is experimental. A device report identified an Android 16/Transsion audio-listener incompatibility when enabling the main switch on an Infinix. The user reports that the main switch works with an audio-compatibility candidate and a chat opens, but the Repeat button is missing. A discovery problem has not been established. The audio listener is disabled when the incompatibility occurs. Do not rely on the candidate for calls or critical communication. Crash-free operation, successful delivery, and receiver stability cannot be guaranteed.

## Important installation warning

The build uses Android's **public AOSP test key**, because its certificate matches the supplied APK's signer. This is a publicly known private key, not a secure release key, and matching it does not prove who made the original or the patch. The patched APK has the same package and version and **may replace the installed original while retaining its data and permissions**. Do not install it over a daily-use or system-critical app. Back up data first and use a disposable, supported test device; system-app update/restore behavior depends on the manufacturer.

The original requires Android 13/API 33 or later, contains only `arm64-v8a` native libraries, and relies on Transsion/OEM interfaces. The unchanged manifest still requests the original permissions. An otherwise compatible device may reject the installation or fail to run it.

## Permission-warning update

The original startup screen treats `BLUETOOTH_PRIVILEGED` and `WRITE_SETTINGS` like ordinary runtime permissions and blocks if they are denied. Android does not let a normal user-installed app grant the former through Settings; the latter is special access rather than an ordinary runtime prompt. The updated build removes only these two from that startup gate, aligning it with the original Bluetooth service's 12 permission checks. The manifest is unchanged: the update does **not** grant, emulate, or bypass either permission.

The app can still show the warning if other required permissions are denied or a request is interrupted. If you are comfortable with the requests, check **Settings → Apps → UltraLink → Permissions** for Nearby devices, Microphone, Location (including precise location), Phone and Contacts, and enable Notifications separately if shown. The app may also request **Display over other apps**. Do not clear app storage to troubleshoot. An OEM system-only feature may still fail without the privileges, even after the startup warning is resolved.

## Reported Infinix crash

The user reported that the permission-update build closes when enabling the main option on an Infinix X6895B running Android 16/API 36. They said the original app worked before they uninstalled it, USB debugging is blocked by MDM, and turning Bluetooth on first did not help. The opt-in diagnostic identified a `NoSuchMethodError`: the service attempts to construct `com.transsion.os.audio.IAudioModeChangeListener$Stub` with a no-argument constructor that the device's `/apex/com.transsion.mi.os.framework/javalib/os-framework.jar` does not provide. This is an observed vendor/framework ABI mismatch at service startup, not a proven MDM permission denial. Other issues could still exist after this crash is addressed.

Do not uninstall or clear app storage as a diagnostic step. On an MDM-managed device, use debugging only if the administrator allows it; do not bypass device restrictions. If a computer and approved USB debugging are available, collect only the crash details after reproducing the problem:

```sh
adb logcat -v threadtime -s AndroidRuntime:E libc:F DEBUG:F
```

Share only the relevant `FATAL EXCEPTION` / `Caused by` lines, with device addresses, phone numbers, and other private information removed. A native crash may instead appear under `libc` or `DEBUG`. The log doesn't prove the patch is safe, but can identify the immediate failure.

## Android 16 audio-compatibility candidate

The optional `UltraLink_2.0.4.11-audio-compat-test.apk` retains the repeat feature, permission-gate update, and opt-in diagnostic. It wraps only the service's vendor audio-mode listener registration. If—and only if—the error message identifies the reported missing `IAudioModeChangeListener$Stub.<init>()V` constructor, the candidate skips that registration, logs the error, and leaves its manager field null so the original cleanup skips unregistering an unregistered listener. Other `NoSuchMethodError`s are rethrown, and devices without this failure keep the original registration path. The app manifest and permissions are unchanged. This does not bypass MDM and does not grant privileged access.

**Trade-off:** On the affected path UltraLink will not receive the vendor's audio-mode callbacks, which the original uses to react to other apps' call/audio states. Voice calls, interruption handling, and behavior during other calls may be unreliable. Do not depend on the candidate for calls or safety-critical communication. The user reports that the main switch now works and that a chat can open, but the Repeat button is missing. The other phone reportedly has UltraLink running; repeated delivery is not yet validated.

Only install it as an update if the device administrator permits it. Do not uninstall the current app, clear storage, or bypass an installation restriction; updating may still be rejected or affect data. If an old diagnostic report appears after updating, use **Delete report** inside the diagnostic screen (this removes only its diagnostic files), reopen the app, and choose **Enable** before reproducing any further crash. Review/redact reports before sharing them.

## Repeat-button visibility candidate

The user reports a missing Repeat button in an open chat; the exact cause is not confirmed. Static inspection shows that `ChatActivity` creates the original handler and inflates its layout before the guarded install hook, and that both supplied chat layouts place the text field in a `LinearLayout` named `tran_chat_input_layout`. The previous patch silently logged install failures and put its control in a floating content overlay.

The next test candidate places the button inside the original input row instead, allowing the text field to use the remaining width. Switch to text mode with the keyboard icon if needed. While a batch is running, changing to a state in which the input or Stop button is hidden causes the queue to stop before its next attempt. If the control cannot be installed, an on-screen dialog reports only an install stage and exception type (or `missing`); it does not collect the draft, device identifier, exception message, or stack trace, and sends nothing automatically. A brief toast announces that the button was added; it does not prove the button is actually visible or tappable on the device. This is an experimental candidate, not a confirmed fix.

## Preliminary Android 8 / non-Transsion feasibility check

As a hypothetical baseline, consider a non-Transsion phone with Android 8.0 (API 26), a 64-bit ARM OS and standard Bluetooth. No actual model was supplied, and no Android 8 device or emulator was available for this static investigation. The present APK still declares min SDK 33, so it cannot normally be installed on this baseline. Simply lowering that declaration would not be a compatibility fix:

- The original activity initialization unconditionally invokes `Window.setNavigationBarContrastEnforced`, which is not in the Android 8 framework. On the inspected path this would fail on API 26 without a guarded alternative.
- The activity and service permission lists unconditionally check Bluetooth and notification permissions introduced after Android 8. A legacy branch must request/check only platform-appropriate permissions without granting or bypassing permissions.
- `BtChatService` also calls newer platform APIs on applicable paths, constructs Transsion audio components, and initializes vendor SDK components. The existing audio workaround only catches the particular reported Android 16 `NoSuchMethodError`; it does not make these components available on a different brand.
- Home discovery relies on vendor-specific `WMCNAME`/`WMCVER` Bluetooth broadcast extras. Normal Android discovery and any required advertising/connection negotiation would need adaptation. The protocol is not fully established, so compatibility with an unchanged Infinix peer cannot be assumed.
- All shipped native libraries are ARM64; an Android installation with only a 32-bit ABI has no matching native libraries in the supplied APK. Their ELF Android-ident notes indicate build targets at API 21, 30 and 33, which is a further reason to check actual native symbol compatibility; the notes alone do not prove which OS versions can load them.

A responsible staged port would keep the supplied APK as its base, preserve the existing Infinix candidate, handle OS-version checks and permissions, then validate launch, standard Bluetooth discovery/connection, one text message and a small repeat batch with two real devices. Voice/media and 32-bit support are separate unverified work. No Android 8 APK has been created or tested by this feasibility check.

## Optional on-device crash diagnostic

The separate `UltraLink_2.0.4.11-diagnostic.apk` is **not a fix**: it contains the same permission-update and repeat feature, plus an opt-in reporter for one uncaught Java exception from this app. It does not add permissions, read the system log, bypass MDM, or transmit reports. The user must explicitly enable recording; the error, stack, cause, thread, device model and Android version are saved to the app's private cache, which Android may clear. The report can contain personal information and should be reviewed and redacted before sharing. Only the diagnostic files are removed by **Delete report**. There is no guarantee the app can capture native crashes, system termination, caught exceptions, failures before installation of the handler, or failures in another process.

If the device administrator permits the update, it may be installed over the existing modified UltraLink without uninstalling it; installation and data retention are not guaranteed, particularly on managed devices. Never bypass an installation block, uninstall the existing app, or clear app storage to use the diagnostic. Open UltraLink from its app icon, choose **Enable** on the diagnostic prompt, trigger the crash, then open the app from its icon again. A captured report appears before the original main screen; choose **Copy & close**, redact private details before sharing, or choose **Delete report** to remove only the report and stop recording. If the next launch says **Crash recording is on** rather than showing details, the failure was not captured. This build has passed static checks and JVM tests with fake Android classes; it has **not** been tested on an Android device.

## Using the feature

1. Connect to the intended device and open its chat. Use only with the recipient's consent.
2. If necessary, tap the keyboard icon to switch to text mode. Type one message in the normal chat input and tap **Repeat** beside the input.
3. Enter a count from **1 to 4,000**, select **Continue**, check the device identifier and warning, and select **Start**. Nothing is attempted until Start is selected.
4. The button changes to **Stop attempts/total**. Tap it to stop new attempts. The counter is attempts through the original send path, **not confirmed deliveries**; messages already handed to the original service may still finish after Stop.

Attempts are spaced by at least 1.5 seconds, so 100 takes about 2 minutes 29 seconds and 4,000 about 1 hour 40 minutes, plus processing time. The chat must stay in the foreground; the button keeps the screen awake while running. Leaving, locking, or backgrounding the chat cancels the batch. In the inline-button candidate, if the composer or Stop control is hidden, the batch also stops before the next attempt. A changed/disconnected peer or an invalid payload is checked before each attempt and stops subsequent attempts. Avoid sending other messages during the batch.

The patch checks the original 500-byte text-input limit and the original service's 1,000-byte serialized UTF-8 text envelope, including the current user information. The original app's receiver appears to read an unframed stream, so even paced attempts can be combined, truncated, delayed, or lost. Thousands of attempts also add chat-history records and can place substantial load on both devices.

## What changed and what was checked

- The earlier patch added a floating overlay button; the visibility candidate instead adds a button to the original `ChatActivity` message input row. Both invoke the original chat handler with message code `1001` on the main looper rather than writing Bluetooth packets themselves.
- Only one repeat callback is scheduled at a time. Stop/background cancellation, a fixed upper bound, connection/peer checks, payload checks, synchronous send errors, and stale-callback protection are covered by tests.
- The build copies all original non-signature ZIP entry contents unchanged except `classes.dex`, adds `classes2.dex` for the patch, and signs the output. The manifest and resources are unchanged. The input file's SHA-256 is checked before and after the build.
- The generated archives passed ZIP/DEX integrity checks, 16-KiB alignment checks for stored native libraries, and Android v2/v3 signature verification. In the earlier permission-update build, a decoded instruction comparison found the same 3,548 primary classes and 22,945 methods; only the three chat lifecycle methods and two startup permission-gate methods changed.
- Sixteen Python tests, the plain-Java queue and exact-error matcher tests, the repeat UI smoke test, and the diagnostic smoke test with fake Android classes passed. The updated UI smoke test exercises both input-row variants, installation failure/rollback and privacy-limited error reporting, and stopping when the inline control becomes hidden. The fakes do not test Android rendering, OS lifecycle behavior, device permissions, or Bluetooth.
- Compared to the audio-compatibility candidate, the decoded visibility candidate changes only `ChatActivity`'s guarded install-failure handler in the primary DEX and replaces/adds repeat UI helper classes in the secondary DEX. The queue, audio matcher, crash-diagnostic helpers, manifest, resources, libraries, and all other ZIP entry contents are unchanged. These are static/JVM checks, not proof of runtime equivalence.

For the generated artifact delivered in this session:

| Item | SHA-256 |
| --- | --- |
| Original input APK | `15c78a6e0df61d89f0c3b5ab8f5953f2182128dce6c38cdbe19ba3a6f3b153fd` |
| Earlier repeat APK | `bf1d3697129f943bd1aad4b609576a6c0a6b0dad69a30213a836e6316002e8e9` |
| Updated repeat APK with permission-gate fix | `f19f38a470111bebfedec4e04354dba30cd8cc64cc3805d6644b9f1b0ccaae2b` |
| Optional crash-diagnostic APK (not a fix) | `18f494734b4aea2bb47bce724fc3f9b165eb03d43bc3e69e344866141bf40540` |
| Audio-compatibility test candidate | `77f67d4962b6765a7389058e279a707a6f9a9ecb4a4035931c975d06143c1f14` |
| Repeat-button visibility test candidate | `623559fdfeea43e8f69fed1f3aefa49ec33f9181619ea03f4dadf0390ff91677` |
| Public AOSP test certificate | `a40da80a59d170caa950cf15c18c454d47a39b26989d8b640ecd745ba71bf5dc` |

## Rebuilding

The original APK and toolchain are not stored in this repository. The builder intentionally accepts only the original input hash above and writes to a different `.apk` path. It requires Python 3.10+, a Java runtime, a JDK 8 `tools.jar` containing `javac`, an Android platform JAR, `dx` 1.16, Apktool 2.4.1, Android `apksigner`, and a PKCS#8 key plus X.509 PEM certificate. It runs the Java tests before patching, checks archive contents/alignment and DEX checksums, verifies signatures, and only then replaces the output file.

```sh
python tools/build_repeat_apk.py \
  --apk /path/to/UltraLink_2.0.4.11.apk \
  --out /path/to/UltraLink_2.0.4.11-repeat-permission-fix.apk \
  --java /path/to/java \
  --javac-jar /path/to/tools.jar \
  --android-jar /path/to/android.jar \
  --dx-jar /path/to/dx-1.16.jar \
  --apktool-jar /path/to/apktool_2.4.1.jar \
  --apksigner-jar /path/to/apksigner.jar \
  --key /path/to/testkey.pk8 \
  --cert /path/to/testkey.x509.pem
```

Add `--diagnostic` and choose a distinct output path to build the optional diagnostic APK; the command then also compiles and runs its fake-Android smoke tests and adds the guarded application/launcher hooks. Add both `--diagnostic --audio-compat` for the audio-compatibility test candidate; this also runs the matcher test and patches the service as described above. Without the respective flags, those optional hooks are not included.

The session's build used `jdk4py==21.0.8.2`; `tools.jar` from npm `dataslope-tools-jar@1.0.0`; the `android-16/android.jar` blob `7b08d1559b8b9381514af43459ff67848a297011` from `Sable/android-platforms` on GitHub; `dx-1.16.jar` from npm `@mishguru/jadx-node@3.1.0`; npm `apktool-jar@2.4.1`; and `apksigner.jar` from npm `@postar/apktool-node@0.3.4`. The public test key and certificate are in `aosp-mirror/platform_build`, under `target/product/security/`. These external tools were not independently audited; use trusted copies and do not use a public test key for production.

The build script can accept a different signing key, but then it will not have the same signing identity as the supplied APK and Android normally will not install it as an update over that APK. It must still be tested on an appropriate device.
