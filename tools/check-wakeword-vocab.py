"""Fails the build if none of the wake-word names are in the bundled Vosk model's vocabulary.

Vosk silently drops grammar phrases whose words it does not know (it only logs
"Ignoring word missing in vocabulary"), so without this check a build could ship a wake word
that can never fire. Usage: python tools/check-wakeword-vocab.py app/src/main/assets/vosk-model
"""
import os
import sys
import tempfile

import vosk

NAMES = ["mitra", "meter", "mitre"]
GREETINGS = ["hey", "hello", "hi", "ok"]


def known(model, word):
    # Recognizer construction logs missing words to stderr; capture fd 2 to read them.
    with tempfile.TemporaryFile(mode="w+") as log:
        saved = os.dup(2)
        os.dup2(log.fileno(), 2)
        try:
            vosk.KaldiRecognizer(model, 16000, f'["{word}", "[unk]"]')
        finally:
            os.dup2(saved, 2)
            os.close(saved)
        log.seek(0)
        return "missing in vocabulary" not in log.read()


def main():
    vosk.SetLogLevel(0)
    model = vosk.Model(sys.argv[1])
    found = {w: known(model, w) for w in NAMES + GREETINGS}
    for w, ok in found.items():
        print(f"{w:8} {'in vocabulary' if ok else 'MISSING'}")
    if not any(found[n] for n in NAMES):
        sys.exit("No wake-word name is in the model vocabulary; 'Hey Mitra' could never trigger.")
    if not any(found[g] for g in GREETINGS):
        sys.exit("No greeting word is in the model vocabulary.")


if __name__ == "__main__":
    main()
