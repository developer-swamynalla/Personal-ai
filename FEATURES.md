# Features: implemented vs planned

Legend: 🧪 implemented and tested off-device (unit, scenario or native tests) ·
⚠️ implemented, compiled or reviewed, but not yet run on a device ·
🔜 needs a device to finish or judge · ❌ not planned

"Implemented" means real code paths with no simulated results. Where something is not
available on a phone (no model, service off, no offline voice), the app says why and refuses
to act; it never pretends.

**Nothing in this build has run on a phone yet.** Phases 1–8 are written and tested as far as
is possible without Google's Maven repository and the Android NDK (see README, "What has and
hasn't been compiled"). Your first Android Studio build and device run is the real check.

## Phase 1: foundation and UI

| Feature | Status | Notes |
|---|---|---|
| Multi-module Kotlin project, Hilt, Coroutines/Flow | 🧪 ⚠️ | Core JVM modules compile with Dagger codegen; Android build not compiled here |
| Material 3 UI, light/dark/system theme | ⚠️ | Compose UI has never been compiled (see README) |
| Dashboard, Conversation, Execution monitor, Security, Settings screens | ⚠️ | All values read from real state |
| App-wide approval dialog (Approve / Decline / Stop task) | ⚠️ | Dismissing never approves |
| Model import (.gguf) via file picker, header check, select, delete | ⚠️ | Copies into private storage |
| Zero-network: permissions stripped, build-time check, runtime check | ⚠️ | See NETWORK_POLICY.md |
| No cloud backup / device transfer | ⚠️ | Manifest + data extraction rules |

## Phase 2: on-device model (llama.cpp, GGUF)

| Feature | Status | Notes |
|---|---|---|
| JNI bridge to llama.cpp (pinned v1.1.1), mmap load, CPU inference | 🧪 ⚠️ | Built and run on desktop Linux with a tiny test model; not yet built with the NDK |
| Model's chat template, ChatML fallback | 🧪 | |
| Grammar-forced JSON output for planning | 🧪 | |
| Long prompts in chunks; context-overflow error | 🧪 | |
| Cancel within one token; timeout reported as failure | 🧪 | |
| Settings → Model test: real output, JSON validity, tokens/s | ⚠️ | |
| Plan quality and speed of a real 3B model on a phone | 🔜 | No real model could be downloaded here |
| .task / .litertlm runtimes | ❌ | You chose llama.cpp |

## Phase 3: screen reading (accessibility)

| Feature | Status | Notes |
|---|---|---|
| Accessibility service, node tree → structured screen JSON | 🧪 ⚠️ | Parser tested; service compiled against Android classes |
| Element types, row labels from children, ids, bounds, flags | 🧪 | |
| Password text never captured | 🧪 | |
| Protected apps and locked phone never traversed | 🧪 | |
| Wait until the screen settles after each action | ⚠️ | |
| How well real apps expose their UI | 🔜 | Some apps hide nodes or draw custom UI |

## Phase 4: acting on the phone

| Feature | Status | Notes |
|---|---|---|
| Open apps by name (fuzzy, refuses ambiguous names) | 🧪 ⚠️ | Matching logic tested; launch code compiled |
| Open settings pages, URLs (http/https only), dialer (you press call), share sheet, calendar insert, alarm (clock app shows it) | ⚠️ | |
| Tap, type, scroll, back, home through accessibility node actions | 🧪 ⚠️ | Element resolution tested; gestures compiled |
| Coordinate taps/swipes only when you allow them in Settings | ⚠️ | Off by default |
| Last-moment protected-app check before every UI action | ⚠️ | |

## Phase 5: security hardening

| Feature | Status |
|---|---|
| Security gate fails closed on unknown, stale, empty or protected screens | 🧪 |
| Payment, banking, password-manager and system-security apps protected | 🧪 |
| PIN/OTP/CVV/card/password/biometric/payment wording detected, incl. invisible-character and full-width tricks (Unicode normalization) | 🧪 |
| Never types PINs, OTPs or card numbers; never types into password fields | 🧪 |
| Blocks `upi:`/`intent:`/`file:` links, links with embedded credentials, USSD codes | 🧪 |
| Screen text marked as untrusted in the prompt (prompt-injection defence); risky actions still need approval whatever the screen says | 🧪 |
| Max 30 actions per task | 🧪 |
| Testing against real banking/payment apps | 🔜 (observation only) |

## Phase 6: voice and memory

| Feature | Status | Notes |
|---|---|---|
| Push-to-talk mic in the Agent screen | ⚠️ | Needs Android 12+ (on-device recognizer API); older phones get a clear "type instead" message |
| Speech recognition guaranteed on-device (`createOnDeviceSpeechRecognizer`) | ⚠️ | Never falls back to cloud recognition |
| Telugu and English; per-language check and "Download speech pack" (Android 13+) | ⚠️ | Telugu depends on the phone's recognizer having a Telugu pack |
| "Hey assistant" wake words stripped (English and Telugu) | 🧪 | Push-to-talk only; no always-on listening |
| Spoken replies with offline voices only (voices needing network are skipped) | 🧪 ⚠️ | Numbers, emails and UPI handles are not read aloud |
| Remember conversation (opt-in): AES-256-GCM file, key in Android Keystore | 🧪 ⚠️ | Encryption, tamper and lost-key handling tested with a software key; Keystore code compiled |
| Saved text is redacted (no OTPs, account numbers, emails, UPI handles) | 🧪 | |
| Turning it off, or "Delete all local data", deletes the file and the key | 🧪 | |

## Phase 7: multi-step workflows

| Feature | Status | Notes |
|---|---|---|
| WhatsApp: open, find contact, draft, send only after approval | 🧪 | Scenario test with a scripted model and simulated screens |
| YouTube: open, search, type query (approval), run search | 🧪 | Scenario test |
| Clarifying questions: your next message continues the same task (within 5 minutes) | 🧪 | Steps already done are not repeated |
| Installed apps listed for the planner (payment/banking apps left out) | 🧪 | |
| Same flows on a real phone with a real model | 🔜 | |

## Phase 8: performance and recovery

| Feature | Status | Notes |
|---|---|---|
| Prompt prefix KV cache (system prompt and history not re-read) | 🧪 | Host: 1,100 of 1,110 tokens reused; output identical to a cold run |
| Model released after 10 min in background or on memory pressure; reloaded before the next task | 🧪 ⚠️ | Never while a task runs |
| Task waits up to 60 s for a model that is still loading | 🧪 | |
| Crash notice: after a crash mid-task you're told which task was interrupted (never auto-resumed) | 🧪 ⚠️ | |
| Tablet / foldable layout: side rail and centred column at 600 dp+ | ⚠️ | |
| ARM dot-product build (opt-in flag), GPU offload | ❌ by default | See docs/PERFORMANCE.md for why and how |
| Battery and speed measurements on a phone | 🔜 | |
| Instrumented (on-device) tests | 🔜 | Need a device or emulator; none written yet |

## Tests

- 127 JVM tests (`./gradlew -p tools/jvm-check test`): security gate and regressions, parser,
  prompts, coordinator lifecycle, workflow scenarios, perception, execution logic, voice
  processing, encrypted memory, model residency, crash journal.
- 15 engine tests (`tools/native-check`): 7 engine unit tests plus 8 against the real native
  library (grammar JSON, chunking, cancel, timeout, bad file, prefix cache).

## Known limits (by design or platform)

- Apps that draw custom UIs or hide nodes from accessibility can't be automated reliably.
- `FLAG_SECURE` is not reliably visible to accessibility services; the gate blocks
  conservatively instead of claiming detection.
- The agent will never complete payments, enter PINs/OTPs, or pass biometric prompts. You do
  those steps yourself.
- Voice quality, especially Telugu, depends on what the phone's own speech recognizer and
  text-to-speech engine have installed.
