# Ulink+ — experimental independent Android client

Ulink+ is a **separate, unofficial, text-only APK**, not a modification of the Infinix app. The redesigned 0.3.0 build uses package `io.github.yeaminuli7.ulinkplus.preview` and is labelled **Ulink+ Preview**. It does not contain the original APK, decompiled manufacturer code, native libraries, or vendor services. Leave the manufacturer's UltraLink installed and unchanged on the Infinix phone.

**Compatibility with a real UltraLink device has not been established.** A user installed version 0.1.0 and saw a control-connection failure when trying an unpaired device; this was not a successful UltraLink connection or delivery test. The old error combined connect, invitation write and early read failures, so it did not establish the cause or prove that pairing was required. The classic Bluetooth protocol is inferred from static analysis of the supplied UltraLink 2.0.4.11 build; other versions or OEM devices can behave differently. Its vendor-specific discovery, permissions, invitations, channel lifetime and stream framing may prevent connection or delivery. This is not a universal solution, and neither Android stability nor message delivery can be guaranteed without device tests. Voice calls, images, location sharing, BLE/L2CAP, and background delivery are not implemented.

## Build properties and privacy

- Version 0.3.0-experimental has versionCode **1** because it uses a new package. Its APK SHA-256 is `654136da79712833d34ed91fad3f2d61b533971e6f7a8cc88327fe3b289f68b3`. Earlier published `UlinkPlus-0.2.0-experimental.apk` (SHA-256 `73a4bfd571672ab89c3078b84847671257c647d589f6cc303f927950a84b0c55`) and `UlinkPlus-0.1.0-experimental.apk` (SHA-256 `7622271b3e98f376f7874c819ea81a9173ce6288857a14331baec12257dfe7e3`) are unchanged.
- The redesigned layout puts the main power control first, followed by outgoing/incoming access, recent actual connections, and nearby search. The separate settings screen includes the name, light/dark theme and language.
- English is the default regardless of system locale. The offline language selector also offers Bengali, Hindi, Urdu, Arabic, Spanish, French, Portuguese, Indonesian, Turkish and Simplified Chinese; Arabic and Urdu use right-to-left layout. Translations have not been independently reviewed. Android permission prompts, Bluetooth device names and low-level platform error details may still use the system language.
- Minimum Android **6.0 / API 23**; target API 35. This floor is based on API-reference compilation, not an actual Android 6/8 device test. There are no native libraries, so the APK is not restricted to ARM64. It still requires a working classic Bluetooth implementation and may be blocked by an administrator or device policy.
- No Internet, contacts, microphone, SMS or privileged Bluetooth permission; no background service. Messages and the visible transcript are kept only in memory while the app is open. The chosen name, theme, language, access options, and up to 50 recent successfully opened data connections (Bluetooth address, name and time) are stored locally; **Clear history** removes the recent list. Backup is disabled. The history is not a message archive and doesn't prove delivery. Android 6–11 scan requires the system's Location permission and may require Location enabled. Android 12+ requests Nearby devices permissions appropriate to connecting, stopping discovery, scanning or becoming discoverable.
- **The RFCOMM mode follows the inspected OEM app's `insecure` socket APIs. It is not authenticated and may be vulnerable to interception or tampering.** Don't send confidential information. Accept invitations only from a known person. Checking that the two sockets report the same Bluetooth address is not cryptographic authentication. The paired-only options use Android's local bond state as a filter, not proof of the other person's identity; an attacker may spoof a device address. Incoming **No one** closes Ulink+'s invitation listener, but does not revoke Android's temporary discoverability or block replies over an outgoing connection.
- Disconnecting, switching peer, or leaving the app stops the repeat queue. A socket write already in flight can still complete. The counter is successful local writes, **not peer acknowledgements**. The original's unframed text read can truncate or combine writes; spacing does not prove delivery.
- The old 0.1/0.2 signing key is unavailable. **0.3 installs alongside those builds and cannot update them**; its app settings and contact history are separate and are not migrated. Do not uninstall the old app or clear its data to install this preview. The new preview uses its own experimental signing key, not the manufacturer's or the old Ulink+ key. Its public certificate SHA-256 is `fbeecf3ec785c91f70c178213e01da554dcc1fc46ed401a7fd0e825e6fc0c54c`. A self-signed certificate does not imply manufacturer endorsement. Keep `.ulink-signing/` private and backed up securely if future updates to this preview are needed; it is Git-ignored and may not survive a workspace reset. Never publish the private key.

## Device test

Obtain any required administrator permission before installing or using Bluetooth. Do not bypass device management. If policy blocks installation, ask the administrator. This procedure does not require ADB and does not require uninstalling or clearing the Infinix app.

1. Install `artifacts/UlinkPlus-0.3.0-experimental.apk` on the other phone. It appears separately as **Ulink+ Preview**; it will not replace or import settings/history from an earlier Ulink+ app. Keep the old app and the Infinix UltraLink unchanged.
2. Place both phones nearby and turn on Bluetooth. Open UltraLink on the Infinix, turn **its own main switch on**, and keep it open. On Android 6–11, allow Location for scanning and enable the phone's Location switch if discovery returns nothing. On Android 12+, allow the requested Nearby devices permissions.
3. Open Ulink+ Preview and tap its large power button. Use **Settings** (top right) for your display name, theme and language. Choose outgoing and incoming access on the home screen; incoming invitations always need your approval. The name is sent in invitations and messages, but does not change the phone's system Bluetooth name.
4. Tap **Search nearby** or **Show paired devices**, select the correct Infinix by name/address, and tap **Connect**. Ulink+ waits for a running Bluetooth search to finish stopping before connecting. If the device is unpaired, its dialog also offers **Pair**; accept the system prompts on both phones, then try **Connect**. Pairing is optional for the inferred insecure RFCOMM path and may or may not help. Accept an invitation on UltraLink if one appears.
5. Alternatively, when incoming access is not **No one**, Ulink+ listens while it is on and in the foreground. **Make this phone discoverable** requests temporary Android discoverability, but the manufacturer app may filter non-Transsion devices and may never list Ulink+. Turning Ulink+ off closes its listeners but cannot cancel Android's system discoverability timer.
6. If the data channel opens, send **one short message** and check the Infinix chat screen; then send one short reply from UltraLink and check Ulink+. Socket connection/write success alone is not proof that the other app displayed or saved it. Recent contacts only appear after a data channel opened.
7. Only after both directions work, try **Repeat** with **2**, then a small number. Repeat requires confirmation, accepts 1–4,000, and spaces writes by at least 1.5 seconds after the previous write completes. 4,000 writes take at least about 100 minutes, and may take longer. Keep Ulink+ open and visible. Use it only with the recipient's agreement; **Stop** may leave one write already in flight.
8. If it fails, capture the Ulink+ status without private chat content. This build distinguishes socket creation, control `connect()`, sending the invitation, awaiting the response, and the data channel; it also reports stage-specific timeouts. A control-connect failure can mean the wrong phone, a non-listening UltraLink service, Bluetooth/permission problems, timing, or other stack/OEM incompatibility. Pairing and the discovery wait are troubleshooting changes, not proven fixes. If a session ends, **Resume listening** reopens the invitation listener when incoming access permits it.

## Protocol evidence and limits

See [UltraLink static analysis](ultralink-analysis.md). In the supplied build, outgoing classic control uses UUID `682ede1c-ed3e-3959-b614-7ba71700e024`; a talk request is `C1` followed by the UTF-8 display name, accepted with `C2` or refused with `C3`. After acceptance the inspected requester opens the classic data UUID `a65c79d7-0ef1-3384-b42b-45a29fe94ae9`; the original receiver appears to have a data listener already running. Ulink+ implements both roles experimentally. It treats an accepted control socket closing independently from the data socket because the original schedules an await-channel restart.

Text uses `A1` plus UTF-8 JSON with `text` and a JSON-encoded `user` string containing `deviceName` and `macAddress`. Android normally withholds an app's local Bluetooth MAC, so Ulink+ leaves the latter empty. Serialized JSON is limited to the original sender's observed 1,000-byte cap. Ulink+ reads fragmented/coalesced JSON by balancing delimiters with string/escape awareness; the original's own single-read behavior remains outside our control. `B4` version packets are consumed as a length-prefixed field. Unknown media frames fail closed rather than being interpreted as text. None of these observations establishes a complete wire specification, OEM identity/discovery behavior, or interoperability.

## Build and verification

`tools/build_ulink_plus.py` takes explicit tool paths and requires an existing private PKCS#8 key and X.509 PEM certificate. Do not share the private key. The Android 35 and Android 23 platform jars and a Java compiler, dx, aapt, and apksigner are required. Example, with the tool cache recreated at `$C`:

```sh
C="$HOME/.cache/ulink-plus"
python3 tools/build_ulink_plus.py \
  --java "$C/python/jdk4py/java-runtime/bin/java" \
  --javac-jar "$C/npm/dataslope-tools-jar/package/tools.jar" \
  --android-jar "$C/android-35.jar" --legacy-android-jar "$C/android-23.jar" \
  --dx-jar "$C/npm/mishguru-jadx-node/package/resources/jadx-1.1.0/lib/dx-1.16.jar" \
  --aapt "$C/bin/aapt_64" --apksigner-jar "$C/npm/postar-apktool-node/package/lib/apksigner.jar" \
  --key .ulink-signing/preview.pk8 --cert .ulink-signing/preview-cert.pem \
  --out artifacts/UlinkPlus-0.3.0-rebuild.apk
python3 -m unittest discover -s tests -v
```

For a fresh build with a **new** identity, use a correctly set system clock and create a private signing key only if you do not need to update an existing installation. A different key cannot update the delivered preview. Keep the key private and never overwrite existing signing material:

```sh
umask 077
mkdir -p .ulink-signing
[ ! -e .ulink-signing/new-preview.pk8 ] && [ ! -e .ulink-signing/new-preview-cert.pem ] && [ ! -e .ulink-signing/new-preview-temp.pem ] || { echo 'Signing material already exists; do not overwrite it.'; exit 1; }
openssl req -x509 -newkey rsa:3072 -sha256 -nodes -days 10000 \
  -subj '/CN=UlinkPlus Preview New Experimental Signing' \
  -keyout .ulink-signing/new-preview-temp.pem -out .ulink-signing/new-preview-cert.pem
openssl pkcs8 -topk8 -inform PEM -outform DER -nocrypt \
  -in .ulink-signing/new-preview-temp.pem -out .ulink-signing/new-preview.pk8
rm .ulink-signing/new-preview-temp.pem
```

The builder compiles production classes against API 35, then compiles a temporary copy against API 23 after replacing the guarded API-33 receiver overload and inlining newer permission strings. The generated offline translation table is checked against `ulink-plus/i18n/catalog.json` by `tools/generate_ulink_catalog.py --check`. Six host suites cover packet encoding/fragmentation and custom name, persistent settings/history/language, translation coverage and formatting, repeated-send pacing/cancellation, paired-only filtering and both socket roles over fake Android Bluetooth pipes, connection-stage/timeouts, and UI/permission/lifecycle wiring with fake framework classes. The UI fake checks English default, language switching and persistence, RTL direction and controls, but does not render real screens. The builder then builds a single DEX, packages/alignment-checks, and verifies v1, v2 and v3 APK signing (v1 is needed for API 23). These checks **do not run Android, an actual radio, or UltraLink**. The builder refuses to overwrite any existing output or the earlier published 0.1.0/0.2.0 APKs.

Tool inputs used for this build (SHA-256; a hash identifies the downloaded input, not its trustworthiness):

| Input | SHA-256 |
| --- | --- |
| Android 35 platform jar | `4566663c3876e022b4fa4ced8c8697c4ab1688267f090114fd92d027b32e619b` |
| Android 23 platform jar | `9a05177e0de0ce13d6cbdb0d32225a5a9fd575aa21651e885f7d2fa9c39f6cc4` |
| `dataslope-tools-jar` javac | `d7c44c575209ffec22ed6ca40f2a3ef0e0b710c303d1bf8c51cbc937ea29942a` |
| `dx-1.16.jar` | `992dcd3466d5dca713397a64657e1de4aa622fe03b2d1166d19e96eadd016303` |
| `aapt_64` | `e5df8d2bfbccef9664f3cb4ec808e6bb51c4cc1af4e9b28050a9bf29ae6d61b0` |
| `apksigner.jar` | `eefdd6aed9db9fb849e4c98a50d8741e19d1b674ba6547220bcb9c3ed152123a` |

Official Android documentation on [Bluetooth permissions](https://developer.android.com/develop/connectivity/bluetooth/bt-permissions), [insecure RFCOMM security](https://developer.android.com/reference/android/bluetooth/BluetoothDevice#createInsecureRfcommSocketToServiceRecord(java.util.UUID)), and [connecting Bluetooth devices](https://developer.android.com/develop/connectivity/bluetooth/connect-bluetooth-devices) informed the permission and connection design.
