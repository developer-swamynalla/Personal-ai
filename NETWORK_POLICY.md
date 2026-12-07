# Outbound network policy

**Policy:** the app makes no network connections. Core features (inference, screen
understanding, planning) run on the device.

## How it is enforced

1. **No network permission.** `app/src/main/AndroidManifest.xml` declares `INTERNET`,
   `ACCESS_NETWORK_STATE`, `CHANGE_NETWORK_STATE` and `ACCESS_WIFI_STATE` with
   `tools:node="remove"`, so they are stripped even if a library requests them. Without
   `INTERNET`, Android refuses socket creation for the app's UID.
2. **Build-time check.** `verify<Variant>NoNetwork` (in `app/build.gradle.kts`) reads the merged
   manifest and fails the build if any of those permissions are present. It runs before every
   `assemble` and `check`.
3. **Runtime check.** The Dashboard and Security screens read the *installed* package's
   requested permissions through `PackageManager` and show them. An empty list is what you
   should see.
4. **Defence in depth.** `network_security_config.xml` disallows cleartext and user-added CAs;
   backup and device transfer are disabled.

## Voice

The app uses Android's speech services, which run in other system apps:

- **Speech recognition** goes through `SpeechRecognizer.createOnDeviceSpeechRecognizer`
  (Android 12+), whose contract is that audio is processed on the device. The app does not use
  the regular recognizer, which may send audio to a server. On Android 10 and 11 voice input is
  unavailable for that reason.
- **Spoken replies** use only voices with `isNetworkConnectionRequired == false` and installed
  data, and ask the engine not to use network synthesis.
- **Speech pack download** (Settings → Voice → Download speech pack) asks the system speech
  service to fetch a language pack. That download is done by the system service, not by this
  app, and only when you tap the button.

The mic is used only after you tap it, until you stop speaking; there is no background listening.

## How to audit

```bash
./gradlew :app:verifyReleaseNoNetwork
aapt2 dump permissions app/build/outputs/apk/release/app-release-unsigned.apk
adb shell dumpsys package dev.personalai.agent | grep -i permission
```

## Changing this policy

Adding any network capability requires editing the manifest, the verification task and this
file together, which makes the change visible in review.
