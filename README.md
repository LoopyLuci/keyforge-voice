# KeyForge Voice

An on-device speech-to-text (dictation) app for Android. It runs a streaming speech-recognition model locally via [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) — no audio leaves the device. It works standalone, and is designed to pair with **KeyForge Keyboard**, which hands off to it for dictation and inserts the transcript directly.

- Package: `io.loopyluci.keyforge.voice`
- Minimum SDK: 26 (Android 8.0) · Target / Compile SDK: 35 (Android 15)

## Features

- **On-device dictation** — streaming recognition with a small "draft" model plus a more accurate "finalizer" model for the finished text.
- **Downloadable model packs** — choose from several English models (draft and finalizer) in the Models tab; downloads are resumable and cancellable, and every pack is verified (size + SHA-256) after extraction before it's marked installed.
- **History** — keeps your recent transcripts locally. Tap an entry to copy it; use **Delete** to remove a single entry or **Clear all** to wipe the list.
- **Keyboard integration** — launched from KeyForge Keyboard, it returns the recognized text to the keyboard via an explicit-result `ResultReceiver` handoff (`from_keyboard` + `result_receiver`), so the keyboard inserts the transcript without you pasting.
- **Device stress test** — a built-in profiling tool to check the device can handle the models.
- **Updates** — checks its own GitHub Releases and lets you update in place.

## Install

Download the latest `app-release.apk` from the
[Releases page](../../releases) and install it (allow "install unknown apps" for your browser/file manager).

```bash
adb install app-release.apk
```

## Using it

1. Open KeyForge Voice and go to the **Models** tab.
2. Download a **Draft** model (e.g. Live Draft / Zipformer 20M) and a **Finalizer** model (e.g. Moonshine Tiny for speed, or Moonshine Base for accuracy).
3. Go to **Home** and start dictating. Recognized text is shown and can be inserted.
4. To dictate from the keyboard, make sure KeyForge Keyboard is installed, then use the mic in the keyboard — it opens Voice and returns the text.

From the keyboard's settings, the **KeyForge Voice** card shows whether Voice is installed and lets you **Open**, **Update**, or **Install** it.

## Settings overview

The **Settings** tab includes:

- **Device stress test** — runs a built-in test to gauge model performance on the device.
- **Updates** — current version, update mode, and update controls (below).

## Updates (GitHub Releases)

Voice checks the latest **GitHub Release** for `LoopyLuci/keyforge-voice` and lets you download and install updates. Update modes:

| Mode | Behavior |
|------|----------|
| **Manual** (default) | Check and install updates when you choose. |
| **Automatic downloads** | Download updates silently in the background and notify you; you install when you choose. |
| **Automatic downloads and installs** | Download and install updates automatically in the background. |

Features:
- Shows the current app version.
- Silent background downloads with a progress notification (and a completion/error notification).
- **Share APK** — share the downloaded/update APK from Settings.
- **Share installed APK** — share the currently installed APK.
- The update check uses the GitHub Releases API (`/releases/latest`).

Updates are delivered from this repo's GitHub Releases. See [Updating](#updating) and [Releasing / building](#releasing--building).

## Building from source

Requirements: Android SDK (compileSdk 35), JDK 17+, Android Gradle Plugin 8.7.3, Kotlin 2.0.21, Gradle 8.9 (wrapper included). Voice includes the sherpa-onnx dependency; the first release APK is large because the model libraries are bundled.

```bash
# Debug build
./gradlew :app:assembleDebug

# Release build (requires a configured release keystore — see below)
./gradlew :app:assembleRelease
```

### Release signing

Release builds are signed with a private release keystore. The keystore and its credentials are **not** committed. Locally, provide a gitignored `keystore.properties` at the repo root:

```properties
storeFile=release-key.jks
storePassword=<password>
keyAlias=keyforge
keyPassword=<password>
```

Or supply environment variables (used by CI):

```
KEYSTORE_FILE=release-key.jks
KEYSTORE_PASSWORD=<password>
KEY_ALIAS=keyforge
KEY_PASSWORD=<password>
```

> **Back up your keystore and passwords.** A release build signed with a different key cannot update the existing install in place (it would require uninstall + reinstall, losing app data).

### CI / releases

The release workflow (`.github/workflows/release.yml`) builds the release APK and attaches it to a GitHub Release when a `v*` tag is pushed (or manually). It expects these repository secrets:

- `KEYSTORE_BASE64` — base64-encoded `release-key.jks`
- `KEYSTORE_PASSWORD`
- `KEY_ALIAS` (usually `keyforge`)
- `KEY_PASSWORD`

## Architecture

- `io.loopyluci.keyforge.voice` — the app, its UI (`ui/voice/`), the dictation engine (`voice/`), model packs (`ModelPacks.kt`), and the update module (`update/`).
- Model packs stream from the sherpa-onnx model releases and are verified before use.
- Receives dictation results from KeyForge Keyboard via `from_keyboard` + `result_receiver` extras and returns the transcript through the supplied `ResultReceiver`.

## Upgrading

Check the [Releases page](../../releases) for the latest build, or use the in-app Updates card. Updates are signed with the same release key, so they install over your current copy without losing data.

## License

No license file is included in this repository yet. Contact the maintainer before reusing the code.
