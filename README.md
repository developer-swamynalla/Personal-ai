# Personal Agent: on-device AI agent for Android

A private, on-device assistant that will operate an Android phone from natural-language
requests. All reasoning runs locally, the app has **no network permission**, and every
risky action needs your explicit approval.

**Status: Phase 1 of 8 (foundation + UI).** See [FEATURES.md](FEATURES.md) for exactly what
works today and what is planned. Nothing in the app simulates a capability it doesn't have.

## Build and run (Android Studio)

Requirements: a recent Android Studio with **Android SDK Platform 37** (Android Studio offers
to install it on first sync), JDK 17 or newer.

1. Unzip the project and open the folder in Android Studio (File → Open).
2. Let Gradle sync. It downloads Gradle 9.6.0, AGP 9.5.3 and the libraries.
3. Run the `app` configuration on a device or emulator running Android 10 (API 29) or newer.

Command line:

```bash
./gradlew :app:assembleDebug          # builds app/build/outputs/apk/debug/app-debug.apk
./gradlew test                        # all unit tests (JVM)
./gradlew :app:verifyDebugNoNetwork   # outbound-network policy check (also runs on assemble)
```

The platform-independent core can be built and tested without the Android SDK at all:

```bash
./gradlew -p tools/jvm-check test
```

### What has and hasn't been compiled

This project was written in an environment that can reach Maven Central but not Google's
Maven repository, so:

- **Compiled and tested there:** all pure-Kotlin core modules (`core:model`, `core:security`,
  `core:ai`, `core:memory`, `core:orchestration`): 63 unit tests pass, and Dagger code
  generation for them runs. `core:data`, the DI module and the platform bindings were also
  compiled against the Android 16 framework classes.
- **Not yet compiled anywhere:** the Compose UI in `app/` and the full Android Gradle build.
  Your first Android Studio sync and build is the first real check of those. If it reports
  errors, send them over and they'll be fixed.

## Architecture

```
app/                      Android app: Compose UI, Hilt DI, platform bindings
  ui/dashboard            Agent, model, accessibility and privacy status; quick actions
  ui/conversation         Text conversation, live task status, Cancel
  ui/monitor              Execution monitor + app-wide approval dialog
  ui/security             Permissions, protected apps, local-data deletion
  ui/settings             Model import/selection, theme, language, automation, memory
  platform/               Bindings for capabilities not in this build (report "planned", never simulate)

core/model       (JVM)    Screen snapshot, UI elements, actions, plans, ports (ScreenReader, ActionPerformer)
core/security    (JVM)    SecurityGate, ProtectedScreenDetector, SensitiveDataFilter, RiskClassifier,
                          ConfirmationManager, SecurityPolicy (the auditable block lists)
core/ai          (JVM)    InferenceEngine + ModelManager interfaces, PromptManager, JsonActionParser,
                          ModelFileInspector
core/memory      (JVM)    ConversationMemory, TaskHistory (in memory, bounded)
core/orchestration (JVM)  AgentCoordinator (lifecycle), TaskPlanner, ExecutionVerifier, IntentClassifier
core/data     (Android)   SettingsRepository (DataStore), AndroidModelManager (SAF import),
                          DeviceStatusRepository, LocalDataEraser
```

Agent logic lives in plain Kotlin modules behind ports, so it is unit-testable without a
device. Android adapters (accessibility perception in Phase 3, intent/gesture execution in
Phase 4, llama.cpp/MediaPipe inference in Phase 2) plug into those ports.

### Task lifecycle

`AgentCoordinator` runs one task at a time:

**Understand → Plan → Inspect → Validate → Execute → Verify → Report**

- The model plans at most 3 steps per round, then sees the new screen and plans again.
- Every step goes through `SecurityGate.authorize` against a fresh screen snapshot.
- MEDIUM risk asks for approval (unless you turn that off in Settings). HIGH risk always asks.
- After approval, UI actions are re-validated against a new snapshot before running.
- Each step is verified from the screen afterwards; a mismatch triggers re-planning, and two
  in a row stop the task.
- Protected or unverifiable screens are never sent to the model, only sanitized clear ones.

### Security gate (fail closed)

See `core/security/.../SecurityPolicy.kt` for the full lists. In short, the gate denies:

- any UI action when the screen is unknown, stale, empty, marked protected, inside a
  payment/banking/password-manager/system-security app, has a password field, or shows
  PIN/OTP/CVV/card/payment/biometric wording;
- typing anything shaped like a PIN, OTP or card number;
- non-http(s) links (`upi:`, `intent:`, `file:`, `javascript:` …) and USSD codes.

Android does not reliably expose `FLAG_SECURE` to accessibility services, so the gate combines
app lists, on-screen wording and window signals, and treats anything uncertain as protected.

## Privacy

- No `INTERNET` (or other network) permission. The manifest removes them even if a library
  adds one, and the build fails if any reach the merged manifest. See
  [NETWORK_POLICY.md](NETWORK_POLICY.md).
- No cloud backup or device-transfer of app data.
- Models are imported from files you pick; the app never downloads anything.
- Conversation and task history are in memory only in this build. "Delete all local data"
  clears them, settings, the cache and optionally model files.
