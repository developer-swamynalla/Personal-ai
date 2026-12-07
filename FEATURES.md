# Features: implemented vs planned

Legend: ✅ implemented in this build · 🧪 implemented and tested off-device · 🔜 planned (phase) ·
⚠️ implemented but not yet verified on a device · ❌ not planned

"Implemented" means real code paths with no simulated results. Where a capability is planned,
the app says so on screen and refuses to act; it never pretends.

## Phase 1: foundation and UI

| Feature | Status | Notes |
|---|---|---|
| Multi-module Kotlin project, Hilt, Coroutines/Flow | ✅ | Core JVM modules compiled + Dagger codegen verified; Android build not yet compiled (see README) |
| Material 3 UI, light/dark/system theme, gradients, rounded cards | ⚠️ | Not yet compiled or seen on a device |
| Dashboard: agent, model, accessibility, execution, privacy status | ⚠️ | All values read from real state |
| Conversation screen: text input, live phase, Cancel | ⚠️ | Model replies are labelled "On-device model"; app messages "App status" |
| Execution monitor: plan, steps, risk, errors, pending approvals | ⚠️ | |
| App-wide approval dialog (Approve / Decline / Stop task) | ⚠️ | Dismissing never approves |
| Security screen: permissions, protected apps list, data deletion | ⚠️ | |
| Settings: theme, language, medium-risk auto-approve, memory clear | ⚠️ | Persisted with DataStore |
| Model import (.gguf/.task/.litertlm) via file picker, header check, select, delete | ⚠️ | Copies into private storage; GGUF and .task headers verified |
| Zero-network: permissions stripped, build-time check, runtime check | ⚠️ | |
| No cloud backup / device transfer | ✅ | Manifest + data extraction rules |

## Phase 2: on-device model (this build)

| Feature | Status | Notes |
|---|---|---|
| llama.cpp JNI bridge (pinned v1.1.1), GGUF load via mmap, CPU inference | 🧪 ⚠️ | Run on desktop Linux with a tiny test model; not yet built with the NDK or run on a phone |
| Model's chat template, ChatML fallback | 🧪 | |
| Grammar-forced JSON output for planning | 🧪 | Verified: output is always a JSON object |
| Prompt chunking beyond one batch; context-overflow error | 🧪 | |
| Cancel within one token; 60 s timeout reported as failure | 🧪 | |
| Selected model loads automatically, reloads on change, unloads on delete | ⚠️ | |
| Settings → Model test: real output, JSON validity, measured tokens/s | ⚠️ | |
| Offline question answering in the Agent screen | ⚠️ | Depends on the model you load |
| Task planning shown in the Execution monitor | ⚠️ | Tasks stop at the first device action until Phases 3–4 |
| Plan quality and speed with a real 3B model on a phone | 🔜 needs device | Expect roughly 10–30 s per planning round on CPU; Phase 8 adds prompt caching |
| .task / .litertlm runtimes | ❌ not planned | You chose llama.cpp; these files import but show "use a .gguf model" |

## Core agent logic (built ahead, used by later phases)

| Feature | Status |
|---|---|
| Task lifecycle Understand→Plan→Inspect→Validate→Execute→Verify→Report | 🧪 |
| One task at a time; Cancel stops immediately and rejects pending approvals | 🧪 |
| Security gate, fail-closed on unknown/stale/empty/protected screens | 🧪 |
| Payment/banking/system/password-manager app protection | 🧪 |
| PIN/OTP/CVV/card/biometric screen detection by wording (word-boundary matching) | 🧪 |
| Refuse to type PIN/OTP/card numbers; refuse password fields | 🧪 |
| Block `upi:`/`intent:`/`file:` links and USSD codes | 🧪 |
| LOW/MEDIUM/HIGH risk classification; model can raise risk, never lower it | 🧪 |
| Confirmation manager with timeout = reject | 🧪 |
| Strict JSON plan parser (rejects unknown actions, caps steps) with one repair retry | 🧪 |
| Prompt builder with compact, sanitized screen JSON and bounded history | 🧪 |
| Execution verifier (expected text, foreground app, screen change) | 🧪 |
| Protected screens never sent to the model; sensitive values redacted | 🧪 |
| Redacted task history for the monitor | 🧪 |

## Planned

| Feature | Phase |
|---|---|
| Accessibility service: node tree → `ScreenSnapshot`, live UI change tracking | 3 |
| Intent routing: open apps by name, settings screens, dialer, URLs, share, calendar, alarms | 4 |
| Accessibility actions: tap, type, scroll, back/home; coordinate gestures only when allowed | 4 |
| Protected-window signals from the accessibility layer (secure windows, keyguard) | 3/5 |
| Security testing against real banking/payment apps (by observation only) | 5 |
| Offline speech-to-text (English, Telugu where a model exists) and spoken replies | 6 |
| Persistent, encrypted conversation memory (Android Keystore) | 6 |
| Multi-step workflows (e.g. WhatsApp message with approval), clarification turns | 7 |
| Performance: KV-cache reuse of the system prompt, arm64 dot-product/i8mm builds, optional GPU offload, battery, crash recovery, instrumented and security tests | 8 |

## Known limits (by design or platform)

- Apps that draw custom UIs or hide nodes from accessibility can't be automated reliably.
- `FLAG_SECURE` is not reliably visible to accessibility services; the gate blocks
  conservatively instead of claiming detection.
- The agent will never complete payments, enter PINs/OTPs, or pass biometric prompts. You do
  those steps yourself.
