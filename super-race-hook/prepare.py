"""Package the matching official Frida injector and Java bridge as APK assets."""
import hashlib
import json
import lzma
from pathlib import Path
import shutil
import struct
from race_audio import prepare_audio

VERSION = "17.32.3"
BASE = Path(__file__).resolve().parents[1]


def java_bridge():
    import frida_tools
    bridge_path = Path(frida_tools.__file__).parent / "bridges" / "java.js"
    bridge = bridge_path.read_text()
    if not bridge.startswith("var bridge="):
        raise SystemExit("Unexpected Java bridge format")
    return bridge + "\nconst Java = bridge;\n"


def main():
    import frida
    if frida.__version__ != VERSION:
        raise SystemExit("Expected Frida " + VERSION)
    compressed = BASE / "toolchain" / ("frida-inject-" + VERSION + "-android-arm64.xz")
    if not compressed.is_file():
        raise SystemExit("Missing official Android injector: " + str(compressed))
    binary = lzma.decompress(compressed.read_bytes())
    if binary[:5] != b"\x7fELF\x02" or struct.unpack_from("<H", binary, 18)[0] != 183:
        raise SystemExit("Expected Android ARM64 ELF executable")
    bridge = java_bridge()
    directory = BASE / "nyanplay" / "assets" / "frida"
    directory.mkdir(parents=True, exist_ok=True)
    (directory / "frida-inject").write_bytes(binary)
    source = Path(__file__).with_name("super-race.js").read_text()
    launch = Path(__file__).with_name("launch-control.js").read_text()
    car = Path(__file__).with_name("car-bridge.js").read_text()
    shutil.copyfile(BASE / "nyanplay/build/car-helper-dex/classes.dex", directory / "car-bridge.dex")
    (directory / "java.js").write_text(bridge)
    (directory / "hint.js").write_text(Path(__file__).with_name("hint.js").read_text())
    (directory / "hook.js").write_text(
        "globalThis.NYANPLAY_EMBEDDED = true;\n" + car + "\n" + launch + "\n" + source
    )
    (directory / "media-hook.js").unlink(missing_ok=True)  # stale incremental build
    shutil.copyfile(Path(__file__).with_name("launch.sh"), directory / "launch.sh")
    audio = prepare_audio(directory)
    manifest = {
        "frida": VERSION,
        "source": "https://github.com/frida/frida/releases/download/" + VERSION + "/" + compressed.name,
        "audio": audio,
        "files": {p.name: hashlib.sha256(p.read_bytes()).hexdigest()
                  for p in directory.iterdir() if p.name in {"frida-inject", "java.js", "hook.js", "hint.js", "car-bridge.dex", "launch.sh", "race-in.wav", "race-out.wav"}}
    }
    (directory / "manifest.json").write_text(json.dumps(manifest, indent=2) + "\n")
    print("Packaged Frida " + VERSION + " for Android ARM64")


if __name__ == "__main__":
    main()
