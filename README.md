# Personal Agent: on-device AI agent for Android

A private, on-device assistant that will operate an Android phone from natural-language
requests. All reasoning runs locally, the app has **no network permission**, and every
risky action needs your explicit approval.

**Status: all 8 phases written; not yet run on a phone.** Installing: see [INSTALL.md](INSTALL.md). See [FEATURES.md](FEATURES.md) for
exactly what is tested, what is only compiled, and what still needs a device. Nothing in the app
simulates a capability it doesn't have.

## Build and run (Android Studio)

Requirements: a recent Android Studio with **Android SDK Platform 37**, **NDK 28.2** and
**CMake 3.22.1** (Android Studio offers to install them on first sync), JDK 17 or newer, and
`git` on your PATH. The first build clones llama.cpp (pinned commit) from GitHub and compiles it
for arm64 and x86_64, which takes several minutes.

1. Unzip the project and open the folder in Android Studio (File → Open).
2. Let Gradle sync. It downloads Gradle 9.6.0, AGP 9.5.3 and the libraries.
3. Run the `app` configuration on a device or emulator running Android 10 (API 29) or newer.
4. Copy a GGUF model to the phone (e.g. `Qwen2.5-3B-Instruct-Q4_K_M.gguf`, about 2 GB), then
   Settings → Import model file. It loads automatically. Settings → Run model test shows real
   output and tokens/second.
5. Turn on the agent in Android Settings → Accessibility → Personal Agent (the Dashboard has a
   button that opens that page). On Android 13+ you may first need App info → ⋮ → Allow
   restricted settings, because the app was not installed from a store.
6. Optional: Settings → Voice shows whether this phone can recognize and speak your language
   offline. Tap the mic in the Agent screen to talk (Android 12+).
7. Optional: Settings → Local memory → Remember conversation keeps an encrypted copy of the chat.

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

To try the native llama.cpp bridge on a desktop with any GGUF file, see
[tools/native-check/README.md](tools/native-check/README.md).

### What has and hasn't been compiled

This project was written in an environment that can reach Maven Central but not Google's
Maven repository, so:

- **Compiled and tested there:** all pure-Kotlin core modules (`core:model`, `core:security`,
  `core:ai`, `core:memory`, `core:orchestration`, `core:perception`, `core:execution`,
  `core:voice`): 127 unit and scenario tests pass, and Dagger code generation for them runs.
- **Compiled against Android 16 framework classes** (not with the Android Gradle Plugin):
  `core:data` (including the Keystore key provider), `core:llm`'s Kotlin, `platform:accessibility`,
  `platform:execution`, `platform:voice`, the DI module, `AgentApplication` and the platform bindings.
- **Native bridge:** `llama_jni.cpp` was compiled against llama.cpp v1.1.1 for Linux x86_64 and
  run from the JVM with a tiny random-weight GGUF (real Qwen2 tokenizer): model load, chat
  template, prompt chunking, grammar-forced JSON, cancellation, timeouts, bad-file errors and
  the prompt prefix cache all work (15 tests). It has **not** been built with the Android NDK or
  run on a phone, and no real 3B model was available to test plan quality or phone speed.
- **Not yet compiled anywhere:** the Compose UI and ViewModels in `app/ui` and the full Android
  Gradle build. Your first Android Studio sync and build is the first real check of those. If it
  reports errors, send them over and they'll be fixed.

## Architecture

```
app/                      Android app: Compose UI, Hilt DI, platform bindings
  ui/dashboard            Agent, model, accessibility and privacy status; quick actions
  ui/conversation         Text and push-to-talk conversation, live task status, Cancel
  ui/monitor              Execution monitor + app-wide approval dialog
  ui/security             Permissions, protected apps, local-data deletion
  ui/settings             Model import/selection, theme, language, automation, memory, voice
  di/                     Hilt bindings of ports to Android implementations

core/model       (JVM)    Screen snapshot, UI elements, actions, plans, ports (ScreenReader, ActionPerformer)
core/security    (JVM)    SecurityGate, ProtectedScreenDetector, SensitiveDataFilter, RiskClassifier,
                          ConfirmationManager, SecurityPolicy (the auditable block lists)
core/ai          (JVM)    InferenceEngine + ModelManager interfaces, PromptManager, JsonActionParser,
                          ModelFileInspector
core/memory      (JVM)    ConversationMemory, TaskHistory, EncryptedConversationStore (AES-GCM),
                          ConversationPersistence (opt-in, redacted), TaskJournal (crash notice)
core/orchestration (JVM)  AgentCoordinator (lifecycle), TaskPlanner, ExecutionVerifier, IntentClassifier,
                          ModelResidency (release/reload the model)
core/execution   (JVM)    ElementResolver, AppNameMatcher
core/voice       (JVM)    SpeechInput/SpeechOutput ports, VoiceCommandProcessor, SpokenReply,
                          VoiceCommandManager
core/data     (Android)   SettingsRepository (DataStore), AndroidModelManager (SAF import),
                          DeviceStatusRepository, LocalDataEraser, KeystoreKeyProvider
core/llm      (Android)   llama.cpp JNI bridge (src/main/cpp), LlamaCppEngine, JsonGrammar,
                          ActiveModelLoader
core/perception  (JVM)    UIHierarchyParser, ElementDetector, ScreenAnalyzer, NodeView
platform/accessibility    AgentAccessibilityService, AccessibilityController (ScreenReader),
               (Android)  AndroidNodeView
platform/execution        ActionExecutor (ActionPerformer), IntentDispatcher, GestureController,
               (Android)  InstalledApps (AppCatalog)
platform/voice (Android)  OnDeviceSpeechInput, OfflineSpeechOutput
docs/PERFORMANCE.md       What is optimised, what isn't and why
```

Agent logic lives in plain Kotlin modules behind ports, so it is unit-testable without a
device. Android adapters plug into those ports: llama.cpp inference, accessibility perception,
intent/gesture execution, on-device speech and Keystore encryption.

### Screen perception

- The accessibility service only tracks which app is in front. It reads a window's content
  when the agent asks during a task, never in the background.
- Before reading anything it checks the app and the lock screen: payment, banking, password
  manager and system security apps, and a locked device, are never traversed at all.
- The parser keeps visible, labelled or interactive elements (max 600 nodes / 200 elements),
  clips them to the screen, gives tappable list rows their children's text ("Rahul · See you
  tomorrow"), and never captures password-field text.
- After each action the agent waits until the UI stops changing (300 ms quiet, up to 2.5 s)
  before verifying.

### On-device model

- `LlamaCppEngine` loads the GGUF selected in Settings (memory-mapped, CPU, 4,096-token context,
  2–4 threads) and serializes generations on one thread.
- Every planner call uses a GBNF grammar so the model can only emit a JSON object; the strict
  parser then validates actions. Malformed plans get one repair attempt.
- The model's own chat template is used when llama.cpp supports it, with ChatML as fallback.
- Cancel (button or "stop") stops native generation within one token. Generation times out
  after 60 s and is reported, not treated as success.
- The KV cache of the previous call is reused for the shared prompt prefix, so the system prompt
  is read once, not every planning round.
- The model is released after 10 minutes in the background or when Android is short of memory
  (never during a task) and loaded again before the next task.

### Task lifecycle

`AgentCoordinator` runs one task at a time:

**Understand → Plan → Inspect → Validate → Execute → Verify → Report**

- The model plans at most 3 steps per round, then sees the new screen and plans again.
- Every step goes through `SecurityGate.authorize` against a fresh screen snapshot.
- MEDIUM risk asks for approval (unless you turn that off in Settings). HIGH risk always asks.
- After approval, UI actions are re-validated against a new snapshot before running.
- Each step is verified from the screen afterwards; a mismatch triggers re-planning, and two
  in a row stop the task. A task stops after 30 device actions.
- If the agent asks a question, your next message (within 5 minutes) continues that task.
- If the app dies mid-task, the next start tells you which task was interrupted. It is never
  resumed automatically.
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
- Conversation and task history are in memory by default. "Remember conversation" (off by
  default) keeps a redacted copy encrypted with AES-256-GCM under an Android Keystore key, in
  no-backup storage. Turning it off deletes the file and the key.
- Voice: push-to-talk only. Recognition uses Android's on-device recognizer (audio never leaves
  the phone); spoken replies use offline voices only.
- "Delete all local data" clears conversation (and its encrypted file and key), task history,
  settings, the cache and optionally model files.
