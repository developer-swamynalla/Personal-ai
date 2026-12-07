# Installing Personal Agent on your phone

There is no ready-made APK yet: the app has to be built once (on your computer, or by GitHub
Actions). This guide covers building, installing, and every permission the app asks for.

## What you need

- An Android phone with **Android 10 or newer** (voice input needs Android 12+).
  6 GB RAM minimum, 8 GB+ recommended for a 3B model.
- About 3 GB free on the phone (model file plus app).
- A computer with **Android Studio** (latest), or a GitHub account (option B).
- A GGUF model file, for example `Qwen2.5-3B-Instruct-Q4_K_M.gguf` (~2 GB) or, for 6 GB phones,
  `Qwen2.5-1.5B-Instruct-Q4_K_M.gguf` (~1 GB). Download it on your computer from Hugging Face.

## Step 1: Build the APK

### Option A: Android Studio (on your computer)

1. Unzip `PersonalAgent-phase8.zip`.
2. Android Studio → **File → Open** → choose the `PersonalAgent` folder.
3. Wait for Gradle sync. If it asks to install **Android SDK Platform 37**, **NDK** or
   **CMake 3.22.1**, click Install. The first build also downloads llama.cpp from GitHub and
   compiles it, which takes 5–15 minutes.
4. **Build → Build App Bundle(s) / APK(s) → Build APK(s)**.
   The APK is at `app/build/outputs/apk/debug/app-debug.apk`.
5. If the build fails, copy the error text from the **Build** window and send it over.

Or connect the phone by USB (with USB debugging on, see below) and press **Run ▶**; Android
Studio builds and installs it in one go, so you can skip step 2.

### Option B: GitHub Actions (no Android Studio needed)

The project already includes `.github/workflows/android.yml`. When the code is pushed to a
GitHub repository (private is fine), GitHub builds it and attaches `app-debug.apk` to the run:
repository → **Actions** → latest run → **Artifacts** → `app-debug` (a zip containing the APK).

## Step 2: Install the APK on the phone

1. Copy `app-debug.apk` to the phone (USB, Google Drive, or Nearby Share).
2. Open it with the **Files** app and tap **Install**.
3. Android asks to allow installs from that source: **Settings → Allow from this source** →
   back → **Install**.
4. Play Protect may warn about an unknown app (it is a debug build signed on your computer):
   **More details → Install anyway**.

USB alternative: on the phone, **Settings → About phone → tap Build number 7 times**, then
**Developer options → USB debugging** on. On the computer: `adb install app-debug.apk`.

## Step 3: Permissions and setup

| Permission | Why | How it's granted | Required? |
|---|---|---|---|
| **Accessibility service** | Read the screen and tap/type/scroll for you | Settings → Accessibility (steps below) | Yes, for any phone actions |
| **Allow restricted settings** (Android 13+) | Android blocks accessibility for apps not from a store until you allow it | App info → ⋮ → Allow restricted settings | Yes on Android 13+ |
| **Microphone** | Push-to-talk voice requests | Pop-up the first time you tap the mic | No, only for voice |
| **Set alarm** | Hand an alarm to your clock app (it shows it for you to confirm) | Granted at install automatically | Automatic |
| **Internet** | — | **Not requested.** The app cannot go online. | — |

### Turn on the agent (accessibility)

1. Open Personal Agent once.
2. **Android 13 and newer:** Settings → Apps → Personal Agent → **⋮ (top right) → Allow
   restricted settings** → confirm with your PIN/fingerprint. (If you don't see ⋮, try step 3
   first; Android shows a "Restricted setting" dialog, and the ⋮ option appears after that.)
3. In the app, **Home → Open Accessibility settings** (or Settings → Accessibility → Installed apps /
   Downloaded apps → **Personal Agent**) → switch on → **Allow**.
4. The Home screen should show the accessibility service as on.

Android shows a warning that the app can see your screen and control the phone. That is what
the agent needs to act for you. It never reads payment, banking or password apps, never types
PINs/OTPs, and asks before anything that sends, deletes, buys or publishes.

### Load the AI model

1. Copy the `.gguf` file to the phone (e.g. into Downloads).
2. App → **Settings → AI model → Import model file** → pick the file. Copying ~2 GB takes a
   minute or two.
3. It loads automatically. Tap **Run model test**: you should see a short reply and a
   tokens-per-second figure.

### Optional

- **Voice:** Settings → Voice shows whether your phone can recognize and speak your language
  offline. For Telugu, tap **Download speech pack** if offered. For spoken replies, install an
  offline voice in Android Settings → **Text-to-speech output** (Speech Services by Google →
  ⚙ → Install voice data).
- **Remember conversation:** Settings → Local memory. Off by default; stored encrypted.
- **Battery:** if Android stops the agent during long tasks, set Settings → Apps → Personal
  Agent → Battery → **Unrestricted**.

## Step 4: First test

1. **Agent** tab → type `Open Settings` → the Settings app should open.
2. Then try `Open YouTube and search for lofi music`. It asks for approval before typing; tap
   **Approve**. Watch the steps in the **Monitor** tab.
3. **Cancel** or saying "stop" ends a task at any time.

A planning round with a 3B model on a phone CPU may take 10–30 seconds.

## Removing the app

Settings → Security → **Delete all local data**, then uninstall normally. Uninstalling also
removes the encryption key and imported models.
