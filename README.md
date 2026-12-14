# Ulink+ and UltraLink research

This workspace contains an independently developed **Ulink+** Android app, static analysis of the supplied UltraLink APK, and tools for an earlier unofficial repeat-message modification. The original APK and decompiled manufacturer application are not checked into Git.

## Ulink+ (experimental)

- [User instructions, security, limitations and build details](docs/ulink-plus.md)
- [Independent Ulink+ source and host tests](ulink-plus/)
- Latest redesigned APK: `artifacts/UlinkPlus-0.3.0-experimental.apk`, installed as **Ulink+ Preview** alongside 0.1/0.2, not over them. Its settings and history are separate.
- English is the default; Settings offers Bengali, Hindi, Urdu, Arabic, Spanish, French, Portuguese, Indonesian, Turkish and Simplified Chinese.

Ulink+ is a separate text-only app intended to *attempt* an ordinary classic Bluetooth connection to the unchanged UltraLink app on an Infinix phone. Its minimum is Android 6 (API 23). A user tried version 0.1.0 on a phone, but the connection failed; later builds and actual message delivery have not been verified with UltraLink. Universal compatibility is not established. Socket writes are not delivery confirmations; avoid confidential information over the inferred insecure connection.

## Earlier original-app analysis and repeat patch

The user-approved modified original-app candidate is published on this session branch; its Repeat control was reported visible, but repeated delivery was not confirmed.

- [UltraLink 2.0.4.11 static analysis](docs/ultralink-analysis.md)
- [Repeat-patch usage, safety, verification, and build instructions](docs/repeat-patch.md)
- [Repeat-patch source](repeat-patch/src/com/arena/ultralink/repeat/)
- [APK inventory utility](tools/apk_inventory.py)

The supplied file was named `UltraLink_2.0.4.11.apk.xml`, but is an APK. Use your own copy as the input; no permanent corrected copy is assumed to exist in the workspace. APKs and generated analysis output are ignored by Git, except for the explicitly requested download in `artifacts/`, which was committed and pushed with the user's permission.

## Reproduce the basic inventory

Use Python 3.10 or newer:

```sh
python3 -m venv .venv
. .venv/bin/activate
python -m pip install -r requirements-analysis.txt
mkdir -p analysis-output
python tools/apk_inventory.py /path/to/UltraLink_2.0.4.11.apk > analysis-output/inventory.json
```

The utility reads the archive and Android manifest and prints JSON containing a checksum, ZIP integrity result, permissions, components, native libraries, and parsed signer certificate fingerprints. It does not run the APK or verify Android signature schemes. A parsed signer certificate is not proof of authenticity.

Run the Python tests with:

```sh
python -m unittest discover -s tests -v
```

The repeat build also runs Java queue tests and a smoke test using fake Android classes. **Neither these tests nor the static analysis replace testing on real devices.**
