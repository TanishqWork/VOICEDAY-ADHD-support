#!/usr/bin/env python3
"""Install and set up a personal VoiceDay debug build over USB."""

import argparse
import os
from pathlib import Path
import shlex
import shutil
import subprocess

ROOT = Path(__file__).resolve().parents[1]
PACKAGE = "dev.voiceday.app"


def read_key():
    key = os.environ.get("OPENAI_API_KEY", "")
    if key:
        return key.strip()
    env = ROOT / ".env"
    if env.is_file():
        for line in env.read_text().splitlines():
            name, separator, value = line.strip().removeprefix("export ").partition("=")
            if separator and name.strip() == "OPENAI_API_KEY":
                return value.strip().strip("'\x22")
    return ""


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--serial", help="Android device serial, when more than one device is connected")
    parser.add_argument("--adb", default=shutil.which("adb"), help="Path to Android platform-tools adb")
    parser.add_argument("--apk", type=Path, default=ROOT / "app/build/outputs/apk/debug/app-debug.apk")
    args = parser.parse_args()

    key = read_key()
    if not key or any(character.isspace() for character in key):
        parser.error("Set OPENAI_API_KEY in the project's .env or your environment.")
    if not args.adb:
        parser.error("Install Android SDK Platform-Tools or pass its adb path with --adb.")
    if not args.apk.is_file():
        parser.error("Build the debug APK first or pass it with --apk.")

    adb = [args.adb]
    if args.serial:
        adb.extend(["-s", args.serial])

    # Pass the key over stdin, never as a command argument or part of the APK.
    write_key = (
        'set -e; umask 077; mkdir -p no_backup; '
        'staging="no_backup/.openai-key-$$"; trap \'rm -f "$staging"\' EXIT; '
        'cat > "$staging"; test -s "$staging"; mv "$staging" no_backup/openai_api_key'
    )
    try:
        subprocess.run([*adb, "install", "-r", str(args.apk)], check=True)
        subprocess.run(
            [*adb, "shell", "-T", shlex.join(["run-as", PACKAGE, "sh", "-c", write_key])],
            input=key.encode("utf-8"), check=True,
        )
    except subprocess.CalledProcessError:
        parser.exit(1, "Connect an authorized phone with USB debugging and install a matching VoiceDay debug build.\n")
    print("VoiceDay is installed with OpenAI access on this device.")


if __name__ == "__main__":
    main()
