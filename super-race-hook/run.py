"""Attach the opt-in Super Race prototype to the exact saved OEM build."""
import argparse
from pathlib import Path
import re
import subprocess
import threading
import time
from prepare import java_bridge

PACKAGE = "com.incall.apps.vehiclesetting"
EXPECTED = "e769a32b28aaa460ef8a8ec70d665d6cfa5cbb211f1b2bd3f7236d3088f26eae"


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--serial", required=True, help="ADB and Frida device serial")
    parser.add_argument("--enable", action="store_true", help="Redirect Super Race UI to PURRAGAN")
    args = parser.parse_args()
    import frida

    def adb(*command):
        return subprocess.check_output(
            ["adb", "-s", args.serial, "shell", *command], text=True, timeout=15
        ).strip()

    paths = adb("pm", "path", PACKAGE).splitlines()
    if len(paths) != 1 or not paths[0].startswith("package:"):
        raise RuntimeError("Expected one installed OEM APK")
    remote = paths[0][len("package:"):]
    if not re.fullmatch(r"/[A-Za-z0-9_./+=-]+\.apk", remote):
        raise RuntimeError("Unexpected APK path")
    if adb("sha256sum", remote).split()[0] != EXPECTED:
        raise RuntimeError("Installed OEM APK differs from the analyzed build")

    device = frida.get_device(args.serial, timeout=10)
    session = device.attach(PACKAGE)
    ready = threading.Event()
    errors = []

    def message(event, data):
        print(event)
        payload = event.get("payload", {})
        if event.get("type") == "error" or payload.get("event") == "unavailable":
            errors.append(event)
            ready.set()
        elif payload.get("event") == "ready":
            ready.set()

    script = session.create_script(java_bridge() + Path(__file__).with_name("super-race.js").read_text())
    script.on("message", message)
    try:
        script.load()
        if not ready.wait(10) or errors:
            raise RuntimeError("Hook initialization failed")
        print(script.exports_sync.setenabled(args.enable))
        input("Press Enter to disable and detach. ")
    finally:
        # A disabled script still completes an owned transition on exit. Normal
        # detach should therefore happen after leaving Super Race.
        script.exports_sync.setenabled(False)
        while script.exports_sync.status()["transition"]:
            print("Waiting for Super Race exit before detaching")
            time.sleep(1)
        script.unload()
        session.detach()


if __name__ == "__main__":
    main()
