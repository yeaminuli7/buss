# UltraLink 2.0.4.11: reverse-engineering report

**Analysis date:** 28 October 2026

**Scope:** static analysis of the supplied Android package. The app was not installed, run, or tested against another device. This report describes what the package contains and what its code appears to do; it is not a complete runtime or security audit.

## Executive summary

UltraLink is an **offline nearby-communication app**. Its resources and client code describe nearby-device discovery, connection invitations, text and image messages, recorded voice messages, and real-time voice communication. It stores conversations locally. The manifest does **not** declare `android.permission.INTERNET`; that supports an offline design, but does not prove what separately installed OEM system services may do.

The important complication is that this is not just an ordinary Bluetooth app. It combines classic Bluetooth/RFCOMM and an optional LE L2CAP channel with **Transsion-specific Bluetooth, system UI, and privileged APIs**. A stock Android replacement can reproduce the user experience, but interoperability with the original requires real-device protocol testing and may be limited by those OEM interfaces.

The sample has a valid APK v3 signature, but its certificate matches the publicly distributed **AOSP test key**. Signature validity proves integrity relative to that key; it does **not** establish that this is an authentic production release. Treat it as an untrusted test sample and use an isolated device.

## 1. Sample identity and verification

| Item | Finding |
| --- | --- |
| Supplied name | `UltraLink_2.0.4.11.apk.xml` — despite the extension, its contents are an APK/ZIP archive. |
| Size | 20,279,973 bytes |
| SHA-256 | `15c78a6e0df61d89f0c3b5ab8f5953f2182128dce6c38cdbe19ba3a6f3b153fd` |
| App label / package | `UltraLink` / `com.transsion.intercom` |
| Version | `2.0.4.11` (`versionCode` `20004011`) |
| Android versions | Minimum API 33 (Android 13); target API 35; compiled with API 36. |
| Hardware | Manifest requires Bluetooth LE. The bundled native libraries have only an `arm64-v8a` ABI. |
| Archive | 1,494 ZIP entries, one `classes.dex`; ZIP integrity check passed. |
| Signature | APK v3 verified with Android `apksig`; v1 signature block and the digests of 1,491 signed entries also verified independently. This is not a malware scan. |
| Signer SHA-256 | `a40da80a59d170caa950cf15c18c454d47a39b26989d8b640ecd745ba71bf5dc` — matches AOSP's published `testkey.x509.pem`. |
| Branding | The manifest contains `brand=infinix`, and the package uses Transsion SDKs. Neither is proof of origin. |

The corrected local copy is stored outside the repository at `/home/user/ultralink_reference/UltraLink_2.0.4.11.apk`. The APK and decompiled vendor code are intentionally not committed.

**Tools used:** Androguard 4.1.4 for manifest/DEX metadata, apktool 2.4.1 for resources, JADX 1.1.0 for Java-like code, Android `apksig` 3.5.2 for v3 signature verification, and OpenSSL/Python for v1 signature and entry digest checks. The DEX has 3,548 classes; the decompiler reported 11 errors and many names are obfuscated. Reconstructed code can be incomplete or misleading, especially in complex methods.

## 2. User-facing capabilities

The following are supported by the app's layouts, strings, models, and/or code, rather than by observed use on a phone:

- **Nearby devices:** enable discoverability, scan, show device names and signal indications, and refresh results. A scan is scheduled to stop after approximately 15 seconds in the home-screen code.
- **Invitations:** request a chat or call; the receiver may accept, refuse, or time out. The UI warns that accepting a new connection may disconnect the current one.
- **Conversation:** text entry, message history and unread counts; hold-to-speak and recorded voice messages; send, receive, preview and save images. The UI says images are compressed and older peers may not support them.
- **Calls/intercom:** incoming-call screen, accept/reject, speaker, mute and hang-up controls, and voice audio. An exit prompt refers to a walkie-talkie channel.
- **Settings:** device name, whether the device can be found, launcher shortcut, and records. Depending on an OEM feature flag, the home header also presents either **Who Can Call Me** (`Everyone`, `Contacts`, `None`) or **Share Geographic Location**.
- **Localization:** application-specific strings are present in many locales, including Bengali (`bn-BD`). The presence of resource files does not guarantee complete translation of every screen.

No evidence from this static pass establishes internet accounts, a cloud backend, group chat, mesh relaying, real-world radio range, or reliable operation on arbitrary Android devices. Do not infer those features from similarly named apps.

## 3. Architecture

```text
Launcher activity
  -> MainActivity / home fragment
       -> nearby device list, settings and history
       -> ChatActivity / AnswerActivity / image preview
       -> EventBus events
            -> BtChatService (foreground connected-device service)
                 -> classic Bluetooth discovery and RFCOMM sockets
                 -> optional LE L2CAP socket
                 -> on supported OEM builds: IIntercomManagerService
                    in com.android.bluetooth, callbacks and vendor extensions
                 -> local SQLite database and media files
                 -> Android audio APIs + native codec / TensorFlow Lite models
```

Important components from the decoded manifest:

| Component | Purpose indicated by code/resources | Manifest exposure |
| --- | --- | --- |
| `TranChatLauncherActivity` | Launches the main activity. | Exported launcher. |
| `MainActivity` | Hosts nearby-device/home and history screens. | Exported; includes `VIEW`/login and NFC-related intent filters. |
| `ChatActivity` | Conversation, messages, image and voice controls. | Not exported. |
| `AnswerActivity` | Incoming call / call controls. | Not exported. |
| `ImagePreviewActivity`, `UnlinkDialogActivity` | Image preview and dialog flows. | Not exported. |
| `BtChatService` | Bluetooth state, sessions, audio and message routing. | Exported, with `ACTION_START_CALL`; no component permission is declared. |
| `IslandAliveService` | OEM dynamic-island integration. | Exported; no component permission is declared. |
| `AtomicClientProvider` | OEM atomic-card integration. | Exported, guarded by `com.transsion.permission.atomiccore.safe`. |
| File providers and notification receiver | Media sharing and notification actions. | Not exported in the manifest. |

`BtChatService` uses process-local `UItoServiceEvent` and `ServiceToUIEvent` objects. Its `onBind` implementation does not expose a supported binding interface. An exported service is an **attack surface to review**, not by itself proof of an exploitable issue.

### OEM dependency and stock-Android implications

The app checks `ro.tr_ultralink.feature.version`. When the value is positive, it binds to `android.bluetooth.IIntercomManagerService` in `com.android.bluetooth` and uses OEM callbacks. Other code invokes Transsion helpers for scan mode, audio, system properties and UI.

The home screen calls `BluetoothAdapter.startDiscovery()`, but its discovered-device receiver also expects nonstandard intent extras named `android.bluetooth.device.extra.WMCNAME` and, in one branch, `WMCVER`. A normal Android device is not guaranteed to supply those extras. Therefore, even where standard sockets are available, the original discovery experience may not work on stock Android. The exact OEM service and advertisement format are **not** present in this APK and remain unknown.

The manifest and startup code also request several signature/privileged or special-access permissions, including `BLUETOOTH_PRIVILEGED`, `LOCAL_MAC_ADDRESS`, `WRITE_SECURE_SETTINGS`, `MODIFY_PHONE_STATE`, `INTERACT_ACROSS_USERS_FULL`, and `TETHER_PRIVILEGED`. A normally installed third-party app cannot simply grant these. `WRITE_SETTINGS` and overlay access require separate treatment. The service checks a set of runtime permissions before starting; compatibility needs testing rather than assuming all requested permissions will be available.

## 4. Recovered communication design — preliminary

### Discovery and channels

The service initializes two named communication channels. These UUIDs are generated using Java's `UUID.nameUUIDFromBytes` over the shown strings:

| Channel | Input string | Derived UUID | Observed role |
| --- | --- | --- | --- |
| Await / control | `tranchat.bt.await.channel` | `682ede1c-ed3e-3959-b614-7ba71700e024` | Chat/call request and accept/refuse control. |
| Base / data | `tranchat.bt.text.channel` | `a65c79d7-0ef1-3384-b42b-45a29fe94ae9` | Text, audio, images and call-state traffic. |

The socket code contains `listenUsingInsecureRfcommWithServiceRecord` and `createInsecureRfcommSocketToServiceRecord`. The base channel also has `listenUsingInsecureL2capChannel` / `createInsecureL2capChannel` paths, with a PSM selected at runtime. The precise selection and OEM negotiation need device testing. These APIs are named *insecure*: do not assume authenticated or encrypted transport merely from their use.

### Control bytes

The following unsigned hexadecimal values are derived from signed Java `byte` constants in the await-channel sender/receiver. Request messages append a device-name payload; the sender rejects a payload over 500 bytes.

| Byte | Meaning in code |
| --- | --- |
| `C1` / `C2` / `C3` | Talk request / accept / refuse |
| `C4` / `C6` | Talk request timeout / cancellation |
| `C7` / `C8` / `C9` | Call request / accept / refuse |
| `CA` / `CB` | Call request timeout / cancellation |
| `CC` | Close Bluetooth indication |

### Base-channel message markers

| Byte | Meaning indicated by code | Notes |
| --- | --- | --- |
| `A1` | Text / structured data | UTF-8 payload, limited to 1,000 bytes by the sender. Application text is wrapped in JSON containing `text` and `user`; location can use a `location` field. |
| `A2` | Talk stop | Single-byte control marker. |
| `A5` / `A9` | End call / disconnect channel | The receiver also handles an end-call reply. |
| `B1` | Real-time voice data | Frame layout varies with connection mode and needs verification. |
| `B2` / `B3` | Voice-message data / end | Data chunks use a one-byte length and up to 160 bytes; the end includes an ASCII duration. |
| `B4` / `B5` | Version information / end-call reply | Version receive path reads a one-byte length. |
| `B6` / `B7` | Image-message data / end | Receiver handles length-prefixed chunks up to 160 bytes, then saves the assembled image. |

**These are leads, not a complete interoperable specification.** The text receive path performs a single stream read of up to 1,000 bytes after its marker, and the request path similarly reads a name without an explicit length in the visible code. A stream read can be partial or combine adjacent writes. Confirm framing, timing, retries, transitions, version handling, and LE/OEM differences with two authorized devices before implementing compatibility. In particular, do not assume that one Bluetooth read equals one message.

### Voice and media

The live audio code uses Android `AudioRecord`/`AudioTrack` with 16 kHz settings and conditionally enables acoustic echo cancellation, noise suppression, and automatic gain control. `Codec2Jni` initializes a native codec with 16,000 Hz, one channel and parameter values 3,200 or 9,200. The APK includes Lyra-named TensorFlow Lite models and Lyra symbols in `libjni_codec_transsion.so`; that does not by itself prove complete codec or wire compatibility with any particular public implementation.

The image code copies images smaller than 50 KiB and attempts HEIC compression toward that size for larger images; a fallback can exceed the target. Recorded voice messages shorter than one second are discarded in the visible sender path. Media interoperability, compression behavior and audio quality remain untested.

## 5. Local storage and sensitive data

Initialization opens a SQLite database at the app's internal `files/ucchip.db` and loads table definitions from `assets/table/`:

| Table | Notable fields / purpose |
| --- | --- |
| `bt_attribute` | Key/value attributes, including device name, MAC address, user information and discoverability-related values. |
| `bt_friend` | Device identifier, names, creation time and user information. |
| `bt_chat_list` | Local/remote identifiers, update time, unread count, Bluetooth-user flag and last message. |
| `bt_chat_history` | Sender, recipient, timestamp, message type/status, content blob, direction/rule, attachment and remark. The DAO includes text, audio, talk, system and image types. |

Code stores image and voice-message paths in message history and creates received media under app-specific external-file directories. The manifest sets `allowBackup=true`; the included backup rule files do not define explicit exclusions. Actual backup behavior depends on the Android/device environment and should be verified with representative data.

The location preference defaults to **off** in the inspected code. When enabled on the relevant path, the service sends actual latitude and longitude in a `location` JSON value, not just a displayed distance. A helper computes a distance rounded upward in 10-meter increments, bounded to 10–1,500 meters. Location and discovery metadata should be treated as sensitive. Some diagnostic logging references location or device data; whether it is emitted depends on logging conditions.

## 6. Security and reliability review leads

These are static observations or risks to investigate, **not confirmed exploits**:

1. **Public test signing key.** Anyone with the published test private key can produce an APK with the same signing identity. Verify provenance separately and do not install this over an existing app on a primary phone.
2. **Transport trust.** Insecure RFCOMM/L2CAP APIs are used. This pass did not establish an application-level authenticated encryption scheme for the chat channel; it cannot prove that traffic is encrypted end to end. Test link security and design explicit peer authentication/encryption for a new standalone implementation.
3. **Exported components.** Review authorization and intent validation for the exported service and activity surfaces. The guarded OEM provider has a different access model.
4. **Data handling.** Messages, peer identifiers and media are retained locally; optional location sharing sends coordinates. Decide retention, backup and deletion policies explicitly in a rebuild.
5. **SQL construction.** Several DAO methods concatenate device names or identifiers into SQL strings. Review all input paths and use parameterized queries in new code. The practical impact has not been tested.
6. **Framing and concurrency.** Several visible receive paths assume a single read will supply a payload. Exercise fragmented/coalesced reads, malformed input, disconnects, retries, image bounds and concurrent audio on actual devices.
7. **Platform restrictions.** Audit foreground-service types, microphone access, notification permissions and background-start behavior on Android 13–15. Privileged OEM APIs cannot be assumed available to a Play-distributed app.

## 7. Plan for a rebuild

The first product decision is whether the goal is **a new app with similar features** or **wire compatibility with the original UltraLink**. Those are different projects.

### Phase A — validation before implementation

1. Obtain two compatible physical phones with consent to test, plus a stock Android comparison device if available. Record OS builds, device model, app build and granted permissions. An emulator alone is not sufficient evidence of Bluetooth behavior or native ARM codec compatibility.
2. Capture screen recordings and map onboarding, every screen, prompts, accessibility, permission denial, switching peers, disconnects and background behavior.
3. Record sanitized Bluetooth/HCI logs and app logs with the device owners' permission. Confirm discovery advertisements, role negotiation, both channel UUIDs, PSM exchange, packet boundaries, payload encodings and state transitions. Do not publish personal identifiers, messages or coordinates.
4. Test between two original installs, across app versions and across OEM/stock devices. Determine which behavior depends on the proprietary Bluetooth system service.
5. Produce known-good protocol fixtures and audio/image samples, with fragmentation, partial reads, malformed input and reconnect tests. Verify the codec and rights to any models or assets before reusing them.

### Phase B — clean implementation

- Build a separate Android app with a new package/signing identity; do not overwrite the OEM app. Kotlin, a foreground connection service, a bounded protocol parser, explicit state machines, local persistence and a native Android UI are a practical starting point.
- Implement nearby discovery and invitations first, then text/history, voice notes, images, and finally live audio. Ask for sensitive permissions only when needed. Use platform-supported APIs instead of privileged Transsion-only operations where possible.
- If original-peer compatibility is required, keep a clearly separated compatibility transport and test it against captured fixtures and real peers. If it is not required, use explicit length-delimited framing and authenticated encryption rather than copying uncertain legacy behavior.
- Add device/integration tests for Android 13+, permission denial, background service rules, two-peer interoperability, data deletion, accessibility and localization. Never call a socket write alone proof of remote delivery.

## 8. Evidence locations and reproducibility

Paths below refer to the original APK or to JADX/apktool output; obfuscated source names are tool-version dependent.

| Evidence | Location |
| --- | --- |
| Identity, permissions, activities and services | `AndroidManifest.xml` |
| User-visible copy and call policy | `res/values/strings.xml`, `res/values/arrays.xml`, localized resource files |
| Home, history, chat, incoming call UI | `res/layout/fragment_home*.xml`, `fragment_chat_history.xml`, `tran_activity_chat*.xml`, `activity_answer.xml` |
| Channel setup and service | `com/transsion/intercom/service/BtChatService`, decompiled `x2/C0552c`, `x2/i`, `x2/C0550a` |
| Request/data parsing | Decompiled `x2/C0551b`, `x2/h`, `y2/k`, `y2/e` |
| OEM discovery | Decompiled `A2/e`, `C2/u`, and the `IIntercomManagerService` binding in `BtChatService` |
| Storage | `assets/table/*.sql`, decompiled `i3/C0290a` and `com/transsion/intercom/model/bt/dao/*` |
| Codec/models | `lib/arm64-v8a/*.so`, `assets/codec1_model_coeffs/*`, `com/ucchip/sdk/codec/jni/Codec2Jni` |

The repository includes `tools/apk_inventory.py` to reproduce basic file, archive, manifest, permission, component, and parsed certificate metadata. It is read-only and does **not** verify signatures or execute the application. See the root README for usage.
