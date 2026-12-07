# Installing Mitra on your phone

Mitra is a voice-first assistant that runs entirely on your phone. GitHub builds the app for
you; you only download, install and do a one-time setup.

## What you need

- Android 10 or newer (voice needs Android 12+). 8 GB RAM is ideal for the recommended model
  (a Samsung Galaxy S24 is fine).
- About 3 GB free space.
- The AI model file (free): **Qwen2.5-3B-Instruct, Q4_K_M, `.gguf`**, about 2 GB.
  Search Hugging Face for `Qwen2.5-3B-Instruct-GGUF` and download the file ending in
  `q4_k_m.gguf`. Phones with 6 GB RAM should use the 1.5B version instead.

## Step 1: Download the app

1. Open the repository on GitHub → **Actions** → the newest green run → **Artifacts** →
   `app-debug`. You must be signed in to GitHub to download it.
2. It downloads as a zip. Open it and take out `app-debug.apk`.

## Step 2: Install

1. Open `app-debug.apk` with **My Files**, tap **Install**.
2. If asked, allow installs from this source.
3. If Play Protect warns about an unknown app: **More details → Install anyway**.
4. If an older Personal Agent build is installed and the install fails, uninstall it first.

## Step 3: One-time setup (inside the app)

Open **Mitra**. Tap the orange **Finish setup** pill at the top. It shows four steps, each with
its own button, and each turns green only when the phone confirms it is done:

| Step | What it does | Needed for |
|---|---|---|
| 1. Microphone | Lets Mitra hear you | Everything by voice |
| 2. Tap and type for you (Accessibility) | Lets Mitra press buttons and type in other apps | WhatsApp messages, searching inside apps |
| 3. AI brain | Loads the `.gguf` file you downloaded | Anything beyond simple commands |
| 4. Hands-free "Hey Mitra" | Listens for "Hey Mitra" / "Hello Mitra" from any app | Optional |

**Samsung "Restricted setting" message in step 2:** tap **Open App info** in the app, then ⋮
(top right) → **Allow restricted settings** → confirm. Then tap **Open Accessibility** again,
find **Mitra** under Installed apps, and switch it on.

**Hands-free:** turning it on asks for microphone and notification permission. A small
notification "Mitra is listening" stays while it is on; that is required by Android. It uses
some battery. After a phone restart, open Mitra once to start listening again. On Samsung, set
Settings → Apps → Mitra → Battery → **Unrestricted** so it is not stopped in the background.

## Step 4: Try it

- Tap the big mic and say **"Open YouTube"**. This works right after step 1, without the AI
  model or accessibility.
- With hands-free on, go to any app and say **"Hey Mitra"**. Mitra answers **"Tell me,
  Highness"**; then say your request, e.g. "open WhatsApp".
- For anything that sends, deletes, buys or posts, Mitra asks first ("Highness, shall I…?").
  Tap Yes/No, or say yes/no if you started with "Hey Mitra". An unclear answer counts as no.
- Tap **Stop** on the Home screen to end a task. At a yes/no question, saying "no" or "stop" cancels that step.

Simple commands that work without the AI model: open/launch any app, "search YouTube for …",
alarms ("set alarm for 6:30 am"), "open Wi-Fi/Bluetooth/… settings", "call 98…". Telugu
"YouTube ఓపెన్ చేయి" works too.

With the model, a planning round on the phone takes roughly 10–30 seconds.

## Permissions at a glance

| Permission | Why |
|---|---|
| Accessibility | Read the screen and tap/type for you (step 2) |
| Microphone | Voice commands and "Hey Mitra" |
| Notifications | The "Mitra is listening" notification for hands-free |
| Foreground service (microphone) | Lets hands-free keep listening while you use other apps |
| Set alarm | Hand alarms to your clock app |
| **Internet** | **Not requested. The app cannot go online.** |

Mitra never reads payment, banking or password apps, never types PINs, OTPs or passwords, and
never makes payments or transfers.

## Settings

Tap ⚙ on the Home screen: change the name, how Mitra addresses you ("Call me"), language,
spoken replies, hands-free, the AI model, and memory. Advanced options are hidden behind
**Show advanced settings**. **Privacy & safety** has "Delete all local data".

## Building it yourself (optional)

Android Studio: open the project, run `tools/fetch-wakeword-model.sh` once (downloads the small
offline "Hey Mitra" voice model into the build), then **Build → Build APK(s)**.
